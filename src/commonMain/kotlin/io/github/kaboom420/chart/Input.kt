package io.github.kaboom420.chart

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

internal class Callbacks(
    val focus: () -> Unit,
    val select: ((Trade) -> Unit)?,
    val changeStop: ((Trade, Double) -> Unit)?,
    val click: ((Int) -> Unit)?,
    val inspect: ((Int?) -> Unit)?,
)

private fun ChartState.setWindow(f: Frame, next: Viewport) {
    val result = next.bounded(f.options.rightPadding)
    show(result.left, result.bars)
}

internal fun ChartState.keyEvent(f: Frame, keyboard: KeyEvent): Boolean {
    if (keyboard.type != KeyEventType.KeyDown) return false
    val current = viewport(f.view.revealed, f.view.width, f.options.rightPadding)
    val control = keyboard.isCtrlPressed || keyboard.isMetaPressed
    val pivot = pointer?.x ?: f.view.width / 2
    when {
        control && keyboard.key == Key.Z && keyboard.isShiftPressed -> redo()
        control && keyboard.key == Key.Z -> undo()
        control && keyboard.key == Key.Y -> redo()
        keyboard.key == Key.Escape -> dismiss()
        keyboard.key == Key.MoveHome -> show(0.0, current.bars)
        keyboard.key == Key.MoveEnd -> follow()
        keyboard.key == Key.Zero -> reset()
        keyboard.key == Key.DirectionLeft -> setWindow(f, current.drag(current.width * 0.1f))
        keyboard.key == Key.DirectionRight -> setWindow(f, current.drag(-current.width * 0.1f))
        keyboard.key == Key.Plus || keyboard.key == Key.Equals -> setWindow(f, current.zoom(1.25, pivot))
        keyboard.key == Key.Minus -> setWindow(f, current.zoom(0.8, pivot))
        keyboard.key == Key.Delete || keyboard.key == Key.Backspace -> return deleteSelection()
        else -> return false
    }
    return true
}

private fun ChartState.cursor(f: Frame, p: Offset?, callbacks: Callbacks, inspect: Boolean = true) {
    pointer = p
    val i = if (p != null && p.y in 0f..f.height) f.view.indexAt(p.x) else null
    if (i != cursorBar) { cursorBar = i; callbacks.inspect?.invoke(i) }
    if (pinnedTrade != null || overCard || selectionName != null) return
    val hit = if (inspect && p != null && tool == Tool.CURSOR && stopPreview == null) f.tradeAt(p) else null
    val id = hit?.trade?.id
    if (id != suppressHover) suppressHover = null
    if (id != null && id != suppressHover && hoverTrade != id) {
        hoverOrigin = p ?: Offset.Zero
        hoverTrade = id
    }
}

private fun ChartState.clicked(f: Frame, p: Offset, callbacks: Callbacks) {
    val i = f.view.indexAt(p.x)
    if (p.x > f.view.width || p.y !in 0f..f.height) return
    val drawing = f.drawingAt(this, p)
    when (tool) {
        Tool.ERASER -> drawing?.let { remove(it) }
        Tool.CURSOR -> {
            clearSelection()
            if (drawing == null) {
                val study = f.studyHits.at(p)
                if (study != null) {
                    selectStudy(study.owner, study.key)
                    return
                }
            }
            selectedDrawing = drawing
            val hit = f.tradeAt(p)
            if (drawing == null && hit != null) {
                val value = hit.trade
                if (pinnedTrade == value.id) pin(null) else {
                    hoverOrigin = p
                    pin(value.id)
                    callbacks.select?.invoke(value)
                }
            } else {
                pin(null)
                if (i != null && drawing == null) callbacks.click?.invoke(i)
            }
        }
        else -> {
            if (p.y > f.main.bottom) return
            val anchor = f.anchor(p, magnet) ?: return
            val first = pending
            if (first == null && !tool.single()) pending = anchor else finishDrawing(f, first ?: anchor, anchor)
        }
    }
}

private fun ChartState.finishDrawing(f: Frame, a: Anchor, b: Anchor) {
    add(f.newDrawing(this, a, b))
    if (!stayInTool) tool = Tool.CURSOR
    selectedDrawing = drawings.lastIndex
}

private enum class Drag { NONE, VIEW, PRICE, TIME, MOVE, DRAW, STOP, PINCH }

internal suspend fun PointerInputScope.input(
    state: ChartState,
    current: () -> Frame?,
    callbacks: () -> Callbacks,
) = awaitPointerEventScope {
    var down: Offset? = null
    var prev = Offset.Zero
    var dragging = Drag.NONE
    var downAt = 0L
    var tapAt = -1000L
    var tapPos = Offset.Zero
    var shapeIndex: Int? = null
    var stop: TradeRect? = null
    var startFrame: Frame? = null
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        val f = current() ?: continue
        val cb = callbacks()
        val p = event.changes.firstOrNull() ?: continue
        val to = p.position
        val pressed = event.changes.count { it.pressed }
        val touch = p.type == PointerType.Touch
        val visible = state.viewport(f.view.revealed, f.view.width, f.options.rightPadding)
        val single = event.changes.size == 1
        val type = event.type
        if (type == PointerEventType.Exit && down == null) {
            state.cursor(f, null, cb)
            continue
        }
        if (type == PointerEventType.Scroll) {
            val x = p.scrollDelta.x
            val y = p.scrollDelta.y
            if (abs(x) > abs(y)) state.setWindow(f, visible.drag(-x * 42 * f.density))
            else if (to.x >= f.view.width) state.adjustPrice(exp(-y * 0.12))
            else state.setWindow(f, visible.zoom(exp(-y.coerceIn(-12f, 12f) * 0.18), to.x))
            state.hoverTrade = null
            p.consume()
            continue
        }
        if (pressed > 1) {
            val center = event.calculateCentroid(useCurrent = true)
            val pinch = event.calculateZoom()
            val pan = event.calculatePan().x
            if (pinch > 0 && center.x.isFinite() && pan.isFinite()) {
                state.setWindow(f, visible.zoom(pinch.toDouble(), center.x).drag(pan))
            }
            dragging = Drag.PINCH
            state.pending = null
            state.moving = null
            state.stopPreview = null
            state.hoverTrade = null
            event.changes.forEach { it.consume() }
            continue
        }
        if (dragging == Drag.PINCH) {
            if (pressed == 0) { down = null; dragging = Drag.NONE }
            continue
        }
        if (single && p.pressed && !p.previousPressed) {
            cb.focus()
            if (event.buttons.isSecondaryPressed) {
                state.dismiss()
                p.consume()
                continue
            }
            down = to
            downAt = p.uptimeMillis
            prev = to
            startFrame = f
            dragging = Drag.NONE
            shapeIndex = f.drawingAt(state, to, drag = true)
            stop = if (cb.changeStop != null) f.initialStopHit(to) else null
            state.cursor(f, to, cb, false)
            p.consume()
            continue
        }
        val origin = down
        val initial = startFrame ?: f
        if (origin != null && p.pressed) {
            if (dragging == Drag.NONE && (to - origin).getDistance() > (if (touch) 7f else 2f) * f.density) {
                state.hoverTrade = null
                dragging = when {
                    origin.x > f.view.width -> Drag.PRICE
                    origin.y > f.height -> Drag.TIME
                    state.tool !in listOf(Tool.CURSOR, Tool.ERASER) && !state.tool.single() && origin.y <= f.main.bottom -> Drag.DRAW
                    stop != null && state.tool == Tool.CURSOR -> Drag.STOP
                    shapeIndex != null && state.tool == Tool.CURSOR -> Drag.MOVE
                    else -> Drag.VIEW
                }
                if (dragging == Drag.DRAW && state.pending == null) state.pending = initial.anchor(origin, state.magnet)
                if (dragging == Drag.MOVE) {
                    state.clearSelection()
                    state.selectedDrawing = shapeIndex
                }
            }
            val change = to - prev
            when (dragging) {
                Drag.PRICE -> state.adjustPrice(exp(-change.y / (130.0 * f.density)))
                Drag.TIME -> state.setWindow(f, visible.zoom(exp(change.x / (175.0 * f.density)), origin.x))
                Drag.VIEW -> {
                    state.setWindow(f, visible.drag(change.x))
                    if (state.priceZoom != 1.0 && origin.y <= f.main.bottom) state.adjustPrice(delta = change.y / f.main.height.toDouble())
                }
                Drag.MOVE -> {
                    val index = shapeIndex
                    if (index != null && index in state.drawings.indices) state.moving =
                        index to initial.moveDrawing(state.drawings[index], origin, to, state.magnet)
                }
                Drag.STOP -> {
                    val locked = stop?.trade
                    val value = initial.main.price(to.y.coerceIn(initial.main.top, initial.main.bottom))
                    if (locked != null && value.isFinite()) state.stopPreview = locked.id to value
                }
                else -> Unit
            }
            prev = to
            state.cursor(f, to, cb, false)
            p.consume()
        } else if (origin != null && !p.pressed && p.previousPressed) {
            when (dragging) {
                Drag.NONE -> {
                    val doubleTap = p.uptimeMillis - tapAt < 320L && (to - tapPos).getDistance() < 7 * f.density
                    if (doubleTap && state.tool == Tool.CURSOR && f.tradeAt(to) == null &&
                        f.drawingAt(state, to) == null && f.studyHits.at(to) == null) {
                        if (to.x >= f.view.width) state.resetPrice() else state.reset()
                        tapAt = -1000L
                    } else {
                        val wasCursor = state.tool == Tool.CURSOR
                        state.clicked(f, to, cb)
                        tapAt = if (wasCursor) max(downAt, p.uptimeMillis) else -1000L
                        tapPos = to
                    }
                }
                Drag.DRAW -> {
                    val first = state.pending
                    val last = f.anchor(to, state.magnet)
                    if (first != null && last != null && state.tool != Tool.CURSOR && state.tool != Tool.ERASER)
                        state.finishDrawing(f, first, last)
                }
                Drag.MOVE -> state.moving?.let { (index, drawing) ->
                    if (index in state.drawings.indices) { state.edit(index, drawing); state.selectedDrawing = index }
                }
                Drag.STOP -> {
                    val value = state.stopPreview
                    val item = stop?.trade
                    if (value != null && item != null && item.stop != value.second) cb.changeStop?.invoke(item, value.second)
                }
                else -> Unit
            }
            state.moving = null
            state.stopPreview = null
            state.cursor(f, if (touch) null else to, cb)
            down = null
            dragging = Drag.NONE
            startFrame = null
            stop = null
            p.consume()
        } else if (!touch && !p.pressed && (type == PointerEventType.Move || type == PointerEventType.Enter)) {
            state.cursor(f, to, cb)
        }
    }
}
