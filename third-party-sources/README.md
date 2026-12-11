# Dependency sources

These are the unmodified corresponding sources for the ADB pairing components:

- libadb-3.1.1.zip: https://github.com/MuntashirAkon/libadb-android/tree/3.1.1
- spake2-java-2.2.1.zip: https://github.com/MuntashirAkon/spake2-java/tree/2.2.1
- spake2-c-0d15933.zip: https://github.com/MuntashirAkon/spake2-c/tree/0d15933e5ba3e662cb01245a7ac0dc9fca3eac31

To build Spake2 from these archives, unpack spake2-java-2.2.1.zip, then unpack the contents of spake2-c-0d15933.zip into android/src/main/cpp/spake2-c under that tree. This supplies the exact native submodule referenced by Spake2 2.2.1. Follow its Gradle/CMake build. The native source includes its full upstream notices and licenses.

To use a modified library, replace the corresponding dependency in Island's app/build.gradle.kts with your rebuilt artifact or project, then rebuild the supplied app source. No additional restriction on reverse engineering the app to debug modifications to the LGPL library is imposed.

The Bluetooth artwork is adapted from the Wireless Earbuds, Over-Ear Headphones, and Bookshelf Speaker models by [vinish.dev](https://vinish.dev/free-3d-models/headphones-and-speakers) under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The charging case and detached grille were removed, selected materials were recolored, and the models were rendered to WebP turntables. The APK includes the same credits.

## SnakeYAML

The lyrics parser uses the unmodified Apache-2.0 licensed SnakeYAML 2.5 dependency (`org.yaml:snakeyaml:2.5`). The corresponding upstream sources are in [snakeyaml-2.5-sources.zip](snakeyaml-2.5-sources.zip), downloaded from [Maven Central](https://repo.maven.apache.org/maven2/org/yaml/snakeyaml/2.5/snakeyaml-2.5-sources.jar). A copy of its license is included in the APK.
