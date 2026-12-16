tasks.register("detekt") {
    group = "verification"
    dependsOn(":core:domain:detekt")
}
