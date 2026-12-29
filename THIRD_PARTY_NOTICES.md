# Third-party notices

The MIT license covers original Spindrift code. Third-party dependencies, artwork, and trademarks remain subject to their own terms.

| Component | Upstream terms |
| --- | --- |
| AndroidX Activity 1.10.1, WorkManager 2.10.1, WebKit 1.13.0, AndroidX Test JUnit 1.2.1 and Runner 1.6.2 | [AndroidX source and Apache-2.0 notice](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/LICENSE.txt) |
| Gradle Wrapper 8.11.1 scripts and JAR | Apache-2.0. The JAR includes `META-INF/LICENSE`. [Gradle license](https://github.com/gradle/gradle/blob/v8.11.1/LICENSE) |
| Android Gradle Plugin 8.9.2 (build tool) | Apache-2.0. [Google Maven POM](https://dl.google.com/dl/android/maven2/com/android/tools/build/gradle/8.9.2/gradle-8.9.2.pom) |
| Kotlin 2.1.20 and Kotlin runtime dependencies | [Kotlin license and notices](https://github.com/JetBrains/kotlin/tree/v2.1.20/license) |
| ZXing core 3.5.3 | [Apache-2.0](https://github.com/zxing/zxing/blob/zxing-3.5.3/LICENSE) |
| JUnit 4 | [EPL-1.0](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt) |
| JSON-java 20240303 (JVM tests) | Public Domain as declared by upstream. [JSON-java license](https://github.com/stleary/JSON-java/blob/20240303/LICENSE) |
| Hamcrest Core 1.3 (JUnit dependency) | BSD-3-Clause. [Hamcrest license](https://github.com/hamcrest/JavaHamcrest/blob/hamcrest-java-1.3/LICENSE.txt) |
| Guava ListenableFuture 1.0 | Apache-2.0. [Guava license](https://github.com/google/guava/blob/v26.0/COPYING) |
| Kotlin coroutines 1.7.3 | Apache-2.0. [Kotlin coroutines license](https://github.com/Kotlin/kotlinx.coroutines/blob/1.7.3/LICENSE.txt) |
| JetBrains Annotations 23.0.0 and JSpecify 1.0.0 | Apache-2.0. [JetBrains Annotations POM](https://repo.maven.apache.org/maven2/org/jetbrains/annotations/23.0.0/annotations-23.0.0.pom) · [JSpecify license](https://github.com/jspecify/jspecify/blob/v1.0.0/LICENSE) |
| Pillow 13.0.0 (verification tooling) | [Pillow license](https://github.com/python-pillow/Pillow/blob/13.0.0/LICENSE) |

The Spindrift launcher icon adapts Chawong's *Genshin icon, but it's Eula!* with a Spindrift wordmark and crops and scales the result for Android. Eula is a Genshin Impact character. Spindrift is an unofficial fan project.

The public publication gate stays closed while referenced Moonward and Snap.Hutao source provenance and distribution notices for resolved dependencies are reviewed.

Moonward was consulted for CN daily notes, Passport SMS request fields and record-page entry compatibility. Its MIT license lists Copyright (c) 2023 Scighost and Copyright (c) 2026 TurmoilZoom. [Moonward license at 63f5a4e](https://github.com/TurmoilZoom/Moonward/blob/63f5a4e64412aa301860f31e8e34ea4f390794cd/LICENSE)

Snap.Hutao.Remastered was reviewed as a development reference. Its MIT license lists Copyright (c) 2022-2025 DGP Studio and Copyright (c) 2026 Snap.HutaoRemasteringProject. Source reuse remains to be confirmed. [Snap.Hutao.Remastered license at 81af90d](https://github.com/SnapHutaoRemasteringProject/Snap.Hutao.Remastered/blob/81af90da8647b38b1d82ad2926fe4539af946e20/LICENSE)

## Wish records and bundled artwork

The archive implementation follows [UIGF](https://uigf.org/zh/standards/UIGF.html). The bundled Simplified Chinese name mapping uses the [UIGF dictionary](https://uigf.org/zh/api.html) with item metadata from [genshin-db](https://github.com/theBowja/genshin-db). The offline banner schedule is derived from [Paimon.moe](https://github.com/MadeBaruna/paimon-moe/blob/main/src/data/banners.js).

Genshin Impact, Honkai: Star Rail and Zenless Zone Zero artwork remains the property of its respective owners. Bundled thumbnails use public game images, [miao-plugin](https://github.com/yoimiya-kokomi/miao-plugin), [Paimon.moe](https://github.com/MadeBaruna/paimon-moe), [StarRailRes](https://github.com/Mar-7th/StarRailRes) and [Genshin Optimizer](https://github.com/frzyc/genshin-optimizer). [EnkaNetwork](https://github.com/EnkaNetwork/API-docs) supplies avatar identifiers. No game artwork is offered under the Spindrift MIT license.

Star Rail character and light cone identifiers, Simplified Chinese names and rarity data come from [StarRailRes](https://github.com/Mar-7th/StarRailRes/tree/master/index_new/cn). Zenless Zone Zero agent, W-Engine and Bangboo metadata comes from the [ZZZ-Plugin maps](https://github.com/ZZZure/ZZZ-Plugin/tree/0dd0db4a7a2ae9683fe1b5826ffe8d42c9cdde8e/resources/map). Moonward was also consulted for channel numbering and the record formats.

### Additional offline thumbnails for 2026-12-28-7

The added thumbnails use [StarRailRes](https://github.com/Mar-7th/StarRailRes/tree/master/icon/light_cone), [Biligame ZZZ Wiki](https://wiki.biligame.com/zzz/), and [Genshin Optimizer](https://github.com/frzyc/genshin-optimizer/tree/master/libs/zzz/assets/src/gen/wengines). The ZZZ thumbnails for IDs 1601, 14160 and 54024 have been removed. No player screenshots are used for the current icons. The 2026-12-29-2 build stores the remaining 885 icons as WebP files. Legacy provenance and file hashes are recorded in tools/icon-baseline.json. See tools/ui-preview/icon-sources.json for the per-item source list. Check usage rights before redistribution.
