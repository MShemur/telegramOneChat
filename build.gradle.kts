plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

// On the user's PC the project lives on a network share: keep build output on the local disk.
// CI (GitHub Actions, Linux) uses the default build/ folders.
if (System.getenv("CI") == null && System.getProperty("os.name").startsWith("Windows")) {
    allprojects {
        layout.buildDirectory.set(file("C:/OneChatBuild/out/${project.name}"))
    }
}
