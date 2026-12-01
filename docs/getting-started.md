# Getting Started

Most people should download an installer: see
[Installing & updating](installing.md). The rest of this section is for
building SMEdit from source.

## Requirements

- A **StarMade installation**. SMEdit reads block definitions and textures
  from it, and reads and writes blueprints there.
- 4 GB RAM recommended.
- To build from source: **Java 25** or newer (a JDK, not just a JRE).

## Build and run

From a clone of the repository:

```bash
./gradlew run
```

To build a runnable jar instead:

```bash
./gradlew build
# produces build/libs/SMEdit-<version>.jar
```

!!! tip "GPU selection"
    On Linux laptops with hybrid graphics (Intel + NVIDIA/AMD), SMEdit
    automatically re-launches on the **discrete GPU**. Pass `-software` to force
    the software renderer, or `-igpu` to stay on the integrated GPU.

## First launch

1. SMEdit looks for your StarMade install: the folder it was started from,
   then common Steam and home-folder locations.
2. If it can't find one, it asks you to choose your **StarMade game folder**
   (the folder that contains `StarMade.jar`). SMEdit needs this to run, so
   cancelling quits.
3. The main editor window opens. SMEdit remembers the folder; you can change
   it later in **Settings**.

    <!-- SCREENSHOT: main editor window -->
    ![Main editor window](images/main-window.png)

## Next steps

- [Opening a blueprint](tutorials/opening-a-blueprint.md)
- [Your first Python script](tutorials/first-script.md)
