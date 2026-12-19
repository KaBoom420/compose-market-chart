# Tests and performance

[Home](../README.md) · [Integration](integration.md) · [Feature matrix](gallery.md)

## Verify a download

Download [SHA256SUMS](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.3.0/SHA256SUMS) and the [starter](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.3.0/compose-market-chart-0.3.0-starter.zip) from the same release. The starter includes the source, tested examples and the local Maven repository under `build/staging`. The separately downloadable [Dokka archive](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.3.0/compose-market-chart-0.3.0-dokka.zip) contains offline API documentation. The automatic GitHub source archives do not include prebuilt artifacts.

```sh
# Linux, with just the starter and the checksum list
grep 'starter.zip$' SHA256SUMS | sha256sum --check -
# macOS equivalent
grep 'starter.zip$' SHA256SUMS | shasum -a 256 -c -
```

After extraction, run `python3 tools/verify_publication.py` to inspect artifact digests, coordinates, source JARs, documentation and license files. No GitHub token is required. The installer uses a pinned SHA-256 for each companion starter. To reinstall a modified or obsolete companion, move its directory out of `.market-deps` first.

## Build from a checkout

This build uses Gradle 9.8.1 via the wrapper, Kotlin 2.5.0, Compose Multiplatform 1.13.0, AGP 9.4.1 and JDK 21. For the full build install Android SDK 37 with minor API level 2, the configured build tools and Chrome or Chromium. The desktop starter sample can run independently without an Android SDK. Set `ANDROID_HOME` for source builds and, when needed, `CHROME_BIN` for browser tests. Native Apple linking requires macOS and Xcode.

```sh
python3 tools/bootstrap.py
./gradlew check dokkaGenerate publishAllPublicationsToStagingRepository
python3 tools/verify_publication.py
./gradlew -p examples run --args=--render
```

After the initial downloads, application tests use fixed data by default. Some Gradle tasks still resolve dependencies. `check` compares the public API against checked-in signatures. Use `updateKotlinAbi` deliberately after reviewing an API change. Dokka treats missing documentation warnings as errors.

Move an old `.market-deps` directory aside before bootstrapping a new version. The script checks published archives against the pinned SHA-256 values.

## Verification matrix

| Target | Checked for 0.3.0 |
| --- | --- |
| JVM on Linux and macOS Arm64 | Shared assertions, a four-year synthetic data index, Compose UI tests, extra tabs, controls and provider discovery |
| Android | Host tests and 35 instrumented common tests on an API 34 emulator |
| iOS | 35 common tests on an Arm64 iOS simulator, and compilation for Arm64 devices |
| Browser | 35 common tests compiled to Kotlin/Wasm and run in headless Chrome |
| Public feed, optional | JVM and Chrome candle snapshot and stream, with separate browser REST and WebSocket probes |
| Distribution | Both modules, each with KMP metadata, JVM, Android, iOS Arm64, iOS Simulator Arm64 and Wasm JS publications |

This matrix does not imply a physical-device test or identical graphics performance across platforms. Compose interactions are tested on the JVM. Mobile instrumentation exercises the common calculation and market-data logic. Coverage includes position clipping, no future information in replay tabs, provisional candle replacement, gap handling, rolling annotation rebasing, Heikin-Ashi, alert boundaries, comparison timestamps and order flow totals.

```sh
# Linux / desktop
./gradlew jvmTest testAndroidHostTest wasmJsBrowserTest
# A connected Android test device
./gradlew connectedAndroidDeviceTest
# macOS with an Arm64 simulator and device SDK
./gradlew iosSimulatorArm64Test compileKotlinIosArm64
```

### Editing and trade colors

[Object tests](../src/commonTest/kotlin/io/github/kaboom420/chart/ObjectTest.kt) exercise all 18 drawing types, nested targets, locked shapes and the shared edit history. [Desktop interactions](../src/jvmTest/kotlin/io/github/kaboom420/chart/InteractionTest.kt) exercise mouse, touch and keyboard deletion and inspect the rendered colors across the exit boundary. The last fixture has a gross gain and a net loss after fees. [Indicator interactions](../compose-market-chart-binance/src/jvmTest/kotlin/io/github/kaboom420/chart/binance/ChartIndicatorInteractionTest.kt) check that selecting one of two EMA instances leaves the other intact.

### Live smoke checks

The following opt-in tests use public BTCUSDT futures REST and WebSocket data. No keys, authenticated requests or orders are involved. A network restriction, unsupported location, browser policy or temporary exchange outage can cause failures. The tests do not attempt to route around such restrictions.

```sh
RUN_PUBLIC_FEED=true ./gradlew :compose-market-chart-binance:jvmTest --rerun
RUN_PUBLIC_FEED=true ./gradlew :compose-market-chart-binance:wasmJsBrowserTest --rerun
```

## Four years in one frame

```sh
CHART_BENCHMARK=true ./gradlew :jvmTest --tests '*RenderBenchmarkTest' --rerun
cat build/reports/render-benchmark.txt
```

[Renderer test](../src/jvmTest/kotlin/io/github/kaboom420/chart/RenderBenchmarkTest.kt) · [Index test](../src/jvmTest/kotlin/io/github/kaboom420/chart/LongHistoryTest.kt) · [Reference checks](../src/commonTest/kotlin/io/github/kaboom420/chart/HistoryTest.kt)

The synthetic price source represents 2,103,840 one-minute bars, including a leap day. Five indexed series are visible, three on the price pane and two on the lower pane. An interval index contains 100,000 positions. Every measured frame moves the visible window and asserts that a custom overlay was invoked. In overview mode the window shrinks slightly from the left. The benchmark excludes PNG encoding from timed sections. Rebuilds of the source index and optional indicators are separate from steady-state panning.

One Linux x86-64 software-rendering run used a 1440 × 900 Compose scene at density 1, JDK 21, 25 warm-up frames and 80 measured frames per zoom. Times cover a synchronous off-screen scene render and state update. These values are neither monitor refresh rates nor guarantees on another computer.

| View | Maximum price tiles | Maximum raw bar reads | Median | 95th percentile |
| --- | ---: | ---: | ---: | ---: |
| 140 bars | 140 | 222 | 6.13 ms | 6.91 ms |
| 16,384 bars | 270 | 22 | 9.81 ms | 10.77 ms |
| Four-year overview | 549 | 23 | 20.38 ms | 20.93 ms |

Building the price index took about 92 ms in this run. Generating and indexing the five sample series and positions took another 226 ms. The raw read count includes axes and position labels as well as candles. The series are already calculated for these timings. History downloads, parsing, strategy execution, viewport customizations and OS event delivery are outside the measured interval.

### Why the overview costs less than a full scan

- Complete groups of eight are indexed at successively coarser levels. The original source remains authoritative. The number of additional aggregate candle rows is less than one seventh of the raw count. A compact boundary cache supports Heikin-Ashi opens.
- At viewport edges and the exclusive replay cursor, groups are subdivided until they contain only eligible bars. The cursor always resolves to a raw index.
- Indexed series retain low, high, first and last. Highly compressed, steep line and step plots use a min/max envelope. This can hide ordering inside one tile. Zoom in to inspect the exact path.
- Closed subpixel positions can be summarized together. Longer positions still intersect the viewport when their entry is off-screen.
- Footprints have a minimum bar width. Custom layers should use the visible tile iterator. A host that walks the full history on every frame can defeat these optimizations.

The chart does not set a historical time limit. Platform memory remains finite. Build large indices outside composition, reuse them across frames and start with smaller datasets on constrained devices.
