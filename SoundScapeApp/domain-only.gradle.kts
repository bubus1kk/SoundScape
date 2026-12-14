// :core:domain declares its own JVM, Kover and Detekt plugins via the version catalog.
tasks.register("detekt") {
    group = "verification"
    dependsOn(":core:domain:detekt")
}
