package io.github.ktor_batterypack.gradle.ksp

import java.io.InputStream

object TestFixtures {

    fun loadFixtureText(path: String): String =
        fixtureStream(path)?.bufferedReader()?.readText()
            ?: throw IllegalArgumentException("Fixture not found: $path")

    private fun fixtureStream(path: String): InputStream? =
        TestFixtures::class.java.classLoader.getResourceAsStream(path)
}
