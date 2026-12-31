plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {

    api(files("libs/android.jar"))

    implementation("org.graalvm.polyglot:polyglot:25.6.5.1")
    implementation("org.graalvm.js:js:25.6.5.1")

    api("org.json:json:20261213")
}
