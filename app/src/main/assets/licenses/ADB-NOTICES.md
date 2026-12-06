# On-device ADB dependencies

- LibADB Android 3.1.1, Copyright 2021 Muntashir Al-Islam. Used under Apache-2.0 (also offered under GPL-3.0-or-later). Includes components attributed in its source headers under Apache-2.0, BSD-3-Clause and MIT.
  https://github.com/MuntashirAkon/libadb-android/tree/3.1.1
- Spake2-Java / spake2-android 2.2.1, Muntashir Al-Islam and upstream contributors, LGPL-3.0. Used as a separately replaceable Gradle dependency; no local modifications. Corresponding source is included in the source distribution's third-party-sources folder. Rebuild the supplied project with a replacement dependency to relink a modified version. No additional restriction on reverse engineering for debugging modifications to this component is imposed.
  https://github.com/MuntashirAkon/spake2-java/tree/2.2.1
- Conscrypt Android 2.5.3, The Android Open Source Project / Google and contributors, Apache-2.0 with bundled third-party notices in its LICENSE file.
  https://github.com/google/conscrypt/tree/2.5.3
- Bouncy Castle 1.81, The Legion of the Bouncy Castle Inc. and contributors, MIT-style license.
  https://github.com/bcgit/bc-java/tree/r1rv81

Full license texts are included alongside this notice. Dependency coordinates and versions are in app/build.gradle.kts. This application only connects to the same device; it exposes no arbitrary command console.
