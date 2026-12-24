# Third-party notices

LingoFuse-kotlinAgent is MIT-licensed. It vendors the LingoFuse Kotlin binding
under `src/main/kotlin/lingofuse` from the LingoFuse project:

- LingoFuse Kotlin binding — MIT License, Copyright (c) PassByYou888 and contributors
  - Source: https://github.com/PassByYou888/LingoFuse

Runtime dependency supplied by the installed Kotlin toolchain (not vendored in
this repository; copied into the ignored build output by `build.ps1`):

- Kotlin standard library — Apache License 2.0
  - Source: https://github.com/JetBrains/kotlin

The client and vendored binding have no third-party JSON, logging or build-tool
dependencies: JSON is handled by the binding's own codec, and the native bridge
uses the JDK Foreign Function & Memory API (JDK 22+).