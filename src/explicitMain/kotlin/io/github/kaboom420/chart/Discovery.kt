package io.github.kaboom420.chart

import io.github.kaboom420.indicators.StudyLibrary

/** Explicitly pass Studies on targets without JVM service discovery. */
public actual fun installedStudies(): StudyLibrary? = null
