package io.github.smarttubemobile.data

import org.junit.Assume.assumeTrue

/** Tests that go to the real YouTube run only on demand: ./gradlew :app:testDebugUnitTest -PliveTests */
fun assumeLiveTests() = assumeTrue("Live tests are off", System.getProperty("liveTests") == "true")
