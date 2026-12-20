# Build scripts for the core's modules

The app uses five modules of [MediaServiceCore](https://github.com/yuliskov/MediaServiceCore) and
[SharedModules](https://github.com/yuliskov/SharedModules). Their sources come from the git submodules and are never
edited. Their build scripts are the ones in this folder, not the core's own: those are written for AGP 4 and apply the
`kotlin-android` plugin, which AGP 9 no longer takes.

| Module | Sources | The core's script it mirrors |
|---|---|---|
| `mediaserviceinterfaces` | `MediaServiceCore/mediaserviceinterfaces` | its `build.gradle` |
| `youtubeapi` | `MediaServiceCore/youtubeapi` | its `build.gradle`, as the `ststable` flavor |
| `sharedutils` | `SharedModules/sharedutils` | its `build.gradle` |
| `commons-io-2.8.0` | `SharedModules/commons-io-2.8.0` | its `build.gradle` |
| `j2v8` | `SharedModules/j2v8` | its `build.gradle` |

What is shared by all of them (where the sources are, SDK levels, Java 8 as in the core) is in the root
`build.gradle.kts`; the module list is in `settings.gradle.kts`. Each script here only lists the module's dependencies.
The versions of those are read from the core's own `SharedModules/constants.gradle`, so they follow its updates.

Left out on purpose:

- test dependencies and flavors: the core's tests aren't run here, the app only needs the `ststable` flavor;
- `kotlin-stdlib-jdk7` and the core's coroutines entry: built-in Kotlin adds the standard library, and the core asks
  for coroutines with the Kotlin version number, a release that doesn't exist (the app's version is used instead).

## After updating the submodules

```bash
git submodule update --remote
./gradlew assembleDebug
```

If the core has changed its module list or any of the mirrored `build.gradle` files, the build stops with
`The core's build scripts have changed` and names the files. Then:

1. See what changed, for example `git -C MediaServiceCore diff <old commit> -- youtubeapi/build.gradle`.
2. Bring the same change to the script here: a new or removed dependency, a new module the app needs.
3. Record the check: `./gradlew acceptCoreScripts` (it rewrites `mirrored.sha256`), then build again.
