[![](https://img.shields.io/badge/shed_1.0-passing-dark_green)](https://github.com/gongahkia/shed/releases/tag/1.0)
[![](https://img.shields.io/badge/shed_2.0-passing-green)](https://github.com/gongahkia/shed/releases/tag/2.0)
[![](https://github.com/gongahkia/shed/actions/workflows/ci.yml/badge.svg)](https://github.com/gongahkia/shed/actions/workflows/ci.yml)

# `Shed` - a SHit EDitor

Shed is a [bare-bones](https://www.merriam-webster.com/dictionary/bare-bones), [opinionated](https://dictionary.cambridge.org/dictionary/english/opinionated), [modal text editor](https://carlosbecker.com/posts/ed/).

<div align="center">
    <img src="./assets/logo/shed.png" width="20%">
</div>

## Stack

* *Scripting*: [Java 21](https://www.oracle.com/java/technologies/downloads/#java21), [Java Swing](https://docs.oracle.com/en/java/javase/21/docs/api/java.desktop/javax/swing/package-summary.html)
* *Build*: [Maven](https://maven.apache.org/download.cgi)
* *Test*: [JUnit 5](https://junit.org/junit5/)

## Features

* Written entirely in [Java](https://www.java.com/en/) & [Swing](https://en.wikipedia.org/wiki/Swing_(Java))
* Sensible defaults [out-of-the-box](https://en.wikipedia.org/wiki/Out_of_the_Box)
* First-class [Vim](./docs/KEYBINDS.md) and [Emacs](./docs/KEYBINDS.md) bindings
* Highly customisable via the Theme Gallery and [`~/.shed/config.toml`](./docs/CONFIG.md)
* Command Palette, snippets, LSP completion & symbol navigation, incremental lexical highlighting, and native Markdown preview with GitHub image attachments and Shields SVG badges
* Built-in local [Docker Workbench](./docs/DOCKER.md), [Dev Container](./docs/REMOTE_WORKSPACES.md#local-dev-container-cli), and [SSH mirror](./docs/REMOTE_WORKSPACES.md) workflows
* Multi-root workspaces, portable [`.shed-workspace` / `.code-workspace` folder lists](./docs/WORKSPACE_MANIFESTS.md), project file trees, drag-to-split editor panes, notebooks, integrated terminals, and explicit [remote](./docs/REMOTE_WORKSPACES.md)/Dev Container workflows
* Explicit local [toolchain selection](./docs/TOOLCHAINS.md) for new local development processes across twenty runtime/compiler families
* No [telemetry](https://en.wikipedia.org/wiki/Telemetry) whatsoever
* Detailed API for [UI Actions](https://www.servicenow.com/docs/r/platform-administration/c_UIActions.html) *(initiated by agents!)*
* Bundled-runtime platform installers

## Video of `Shed` editing its own source code

<div align="center">
  <video width="85%" src="https://github.com/user-attachments/assets/b50cf84d-e22a-486f-b8a3-20bb517b222c" controls muted playsinline preload="metadata"></video>
</div>

## Usage

> [!IMPORTANT]  
> Use Java 21 for the JAR or source build.

Choose a published `shed-<version>.jar`, a bundled-runtime platform installer, or a local source build. See [install and troubleshooting](./docs/INSTALL.md) for supported targets and verification.

### Running a published JAR file

1. Install a Java 21 runtime or JDK to run the `.jar` file.
2. Then follow the relevant instructions for your respective operating system.

#### OSX

1. Install a Java 21 runtime or JDK for macOS.
2. From the directory containing the published JAR, run `java -jar shed-<version>.jar [path ...]`.
3. See [install and troubleshooting](./docs/INSTALL.md) for the bundled-runtime macOS arm64 target.
4. For additional reference, see the [JDK 21 installation guide](https://docs.oracle.com/en/java/javase/21/install/installation-guide.pdf).

#### Windows

1. Install a Java 21 runtime or JDK for Windows.
2. From PowerShell in the JAR directory, run `java -jar shed-<version>.jar [path ...]`.
3. See [install and troubleshooting](./docs/INSTALL.md) for the bundled-runtime Windows x64 target.

<p align="center">
  <img src="https://phoenixnap.com/kb/wp-content/uploads/2021/12/java-installation-wizard-complete.png" width="60%"/>
</p>

#### Linux

1. Install a Java 21 runtime or JDK for Linux.
2. From the directory containing the published JAR, run:

```console
$ java -jar shed-<version>.jar [path ...]
```

3. See [install and troubleshooting](./docs/INSTALL.md) for the bundled-runtime DEB target.

### Building `Shed` yourself

1. First run the below commands to install `Shed` locally on your machine.

```console
$ git clone https://github.com/gongahkia/shed && cd shed
```

2. Then run the below commands to build and run `Shed`.

```console
$ mvn -q -DskipTests package
$ java -jar target/shed-2.0.0.jar
```

For daily use from a source checkout, install the local launcher once. `~/.local/bin` must be on your `PATH`.

```console
$ make install
$ shed .
$ shed src/main/java/shed/Texteditor.java
$ shed /absolute/path/to/project /absolute/path/to/file.java
```

`shed` accepts one or more paths. Existing directories become workspace folders and open their file tree; relative paths resolve from the terminal's current directory. During development, `make run .` opens the current folder and `make run path/to/file` opens a file.

On Linux, the launcher automatically caches Java application classes after a normal GUI shutdown to reduce work on later launches. The private cache lives in `${XDG_CACHE_HOME:-~/.cache}/shed/cds` and changes when the JAR or Java executable changes. Use `SHED_CDS=0 shed .` to disable it. CLI/API commands skip this cache. Launching the JAR directly also bypasses it.

### Native installation methods

If you'd prefer, `Shed` also features native installers for the below major platforms. These do not require a separate JDK or JRE.

#### OSX arm64 installer

On macOS arm64 with JDK 21, run `bash scripts/package-macos.sh` to create a DMG with a bundled runtime. See [macOS packaging](./docs/MACOS_PACKAGING.md) for verification and signing/notarization boundaries.

#### Windows installer

On Windows x64 with JDK 21 and WiX available to `jpackage`, run `./scripts/package-windows.ps1` to create an MSI with a bundled runtime. See [Windows packaging](./docs/WINDOWS_PACKAGING.md) for verification and signing boundaries.

#### Linux installer

On Debian-family Linux x64 with JDK 21, `dpkg-deb`, and `fakeroot`, run `bash scripts/package-linux.sh` to create a DEB with a bundled runtime. See [Linux packaging](./docs/LINUX_PACKAGING.md) for installation, verification, and signing boundaries.
