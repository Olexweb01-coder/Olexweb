// Olexweb Meet for Android, the true native app (Kotlin + Jetpack Compose). Its look is taken from Meet's own
// source (app/meet/app.css, components/meet/app/icons.jsx) by tools/look.mjs, and every screen is checked against Meet.
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "OlexwebMeetNative"
include(":app")
