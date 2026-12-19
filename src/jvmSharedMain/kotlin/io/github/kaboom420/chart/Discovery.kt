package io.github.kaboom420.chart

import io.github.kaboom420.indicators.StudyLibrary
import java.util.ServiceLoader

private val provider: StudyLibrary? by lazy {
    ServiceLoader.load(StudyLibrary::class.java, StudyLibrary::class.java.classLoader).firstOrNull()
}

/** Discover a JVM or Android provider through the standard service loader. */
public actual fun installedStudies(): StudyLibrary? = provider
