import org.gradle.jvm.tasks.Jar

group = "dev.zioyre.ramblercustomendpoint"

val patchMetadataSourceSet = sourceSets.create("patchMetadata") {
    java.srcDir("src/patchMetadata/kotlin")
}
patchMetadataSourceSet.compileClasspath += sourceSets.main.get().output
patchMetadataSourceSet.runtimeClasspath += sourceSets.main.get().output

configurations.named(patchMetadataSourceSet.implementationConfigurationName) {
    extendsFrom(configurations["implementation"])
}

patches {
    about {
        name = "Gboard Rambler Custom Endpoint"
        description = "Routes Gboard Rambler voice typing to your own self-hosted streaming STT + LLM / Voxtral gateway (Protocol v1). Off by default; stacks with GboardWu v4.5.0 and Gboard Rambler Enhancements v1.3.8."
        source = "git@github.com:Zioyre/gboard-rambler-custom-endpoint.git"
        author = "Zioyre"
        contact = "https://github.com/Zioyre/gboard-rambler-custom-endpoint/issues"
        website = "https://github.com/Zioyre/gboard-rambler-custom-endpoint"
        license = "GPLv3"
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xcontext-parameters")
    }
}

dependencies {
    implementation(libs.gson)
    add(patchMetadataSourceSet.implementationConfigurationName, libs.gson)
    testImplementation(libs.gson)
    testImplementation(libs.junit)
}

tasks {
    val syncExtensionTask = project(":extensions:extension").tasks.named("syncExtension")

    named<Jar>("jar") {
        dependsOn(syncExtensionTask)
    }

    named<Test>("test") {
        dependsOn(named<Jar>("jar"), syncExtensionTask)
        // Tests read the generated .rve to verify the extension ABI used by our smali hooks.
        systemProperty(
            "rce.extensionDex",
            project(":extensions:extension").layout.buildDirectory
                .file("morphe/extensions/rambler-custom-endpoint.rve").get().asFile.absolutePath,
        )
    }

    register<JavaExec>("generatePatchesList") {
        description = "Generate patches-list.json from the built Morphe patch bundle."
        dependsOn("buildAndroid", patchMetadataSourceSet.classesTaskName)
        classpath = patchMetadataSourceSet.runtimeClasspath
        mainClass.set("dev.zioyre.ramblercustomendpoint.util.PatchListGeneratorKt")
        workingDir = projectDir
    }
}
