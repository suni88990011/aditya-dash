# Project-specific release shrinker rules.
# Keep this file present because app/build.gradle.kts includes it for release builds.
# Add narrowly scoped keep rules here only when a dependency or reflection path needs them.

# Remove unused code but keep names, so crash reports stay readable and nothing that
# looks a class up by name breaks.
-dontobfuscate

# Annotations used by the encrypted-preferences library, not needed at run time.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
