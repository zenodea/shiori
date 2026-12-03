# Downloads on Android

How chapters get onto the phone, what keeps that going in the background, and why it is done this way.
Code: `android/app/.../downloads`, on top of `DownloadLibrary` in `:library`.

## Parts

| File | What |
| --- | --- |
| `DownloadQueue` | The queue and the rules for retrying. Knows nothing about Android; tested with virtual time. |
| `QueueFile` | What is left to do, as JSON in `noBackupFilesDir/download-queue.json`, replaced atomically. |
| `BackgroundDownloads` | `DownloadsFacade`: joins queue, network, settings, notifications and hosts. |
| `DownloadScheduler` | Asks the system for a host. |
| `DownloadJobService`, `DownloadService` | The hosts: they only keep the process alive. |
| `NetworkMonitor`, `ScreenWatcher` | Which network may be used; whether the app is on screen, and the notification question. |
| `PageCheck` | Is this a whole picture? |

The queue runs while its *gate* is open: the app is on screen or a host holds the process, and the network is
one the user allows. When the gate closes, requests in flight stop and the chapter waits; pages already
fetched stay in its temp folder while the process lives. So "Wi-Fi only" applies at once, in both directions.

## What keeps it running

| Android | Started while the app is on screen | Otherwise |
| --- | --- | --- |
| 14 and newer (API 34+) | User-initiated data transfer job | The same job: the system starts it again after the process dies, the network returns or the phone restarts |
| 10 to 13 (API 29 to 33) | Foreground service | Persisted job; up to Android 11 it starts the service again, on 12 and 13 it runs as a plain job of about ten minutes at a time |

Why not the alternatives:

- **WorkManager** adds a dependency with a database for what is one job. Its long-running work is a `dataSync`
  foreground service, with the limits below, and its own retry and constraints would compete with the queue's
  (per-source pauses, waiting reasons, live Wi-Fi setting).
- **A `dataSync` foreground service on API 34+**: from Android 15 on (target 35) it may run six hours in 24, all
  of the app's such services together, then gets `Service.onTimeout` and crashes the app if it does not stop. It
  cannot be started from the background or at boot. So the app has no foreground service type and no
  `FOREGROUND_SERVICE_DATA_SYNC` permission; `FOREGROUND_SERVICE` and `WAKE_LOCK` end at `maxSdkVersion` 33,
  where neither limit exists.
- **A user-initiated data transfer job** is made for this: not subject to app standby quotas or that limit, runs in
  Doze, has network there, survives reboot (`setPersisted`) and is visible and stoppable in the Task Manager. Its
  price: it can only be scheduled while the app is on screen, and it needs a notification within seconds. On API
  36 and 37 the system reported six hours guaranteed and twelve at most per run; when it is stopped, the system
  schedules it again and the queue goes on from the last whole chapter.

The plain *resume job* covers what is left: the app was not allowed to schedule a transfer job, or it waits for
space (looked at again every 30 minutes, and every 30 seconds while the app is open). Beside a running host it is
the safety net, due two minutes later (143 s and 206 s when measured, as Android starts delayed jobs late): it brings back a killed service on API 29 to 33, and it wakes the job scheduler,
which on API 36 and 37 sometimes left a transfer job unstarted after the process was killed. `dumpsys
jobscheduler` then shows the job rescheduled without backoff, every constraint satisfied, within quota, "Ready: true"
and not pending, until the scheduler's next event (a charger, another job) starts it. Nothing is lost, only late.

Force-stop cancels every job; that is the user saying stop. Stop in the Task Manager drops the transfer job but not
the resume job, so a process started after it looks at why the last one ended and schedules nothing. In both
cases the queue goes on when the app is opened next. Swiping the app away stops nothing.

## Permissions and notifications

`POST_NOTIFICATIONS` is asked for once, at the first download. Nothing depends on the answer: jobs and services run
without it, only the notifications are missing. Progress has a Cancel button; finished (only when the app is not on
screen) and failed downloads each get one notification. `RUN_USER_INITIATED_JOBS` and `RECEIVE_BOOT_COMPLETED` (for
persisted jobs; there is no boot receiver) are granted at install. No storage permission.

## Failures

| What happens | What the queue does |
| --- | --- |
| No network, or metered with Wi-Fi only | Waits (`WIFI` or `NETWORK`); requests that failed as the network went do not count |
| Source unreachable, timeouts | Five attempts, 2 s doubling, then the item fails; the next chapters would fail too |
| Rate limit | The whole source pauses for `retryAfter`, or 15 s doubling; five times or more than 15 minutes fails the item |
| Page is no picture or cut off, other source errors | Three attempts, then this chapter fails and the others go on; Retry queues the failed ones |
| Extension gone or not trusted, browser check, incompatible | The item fails at once with a sentence. A source missing for under 10 s (an update) is waited for |
| Less than 100 MB left, or a write fails for lack of space | The chapter's temp files are deleted, the item waits (`STORAGE`) until there is clearly more room than the attempt needed |

One chapter at a time per source with three pages at once; at most three sources side by side.

## No half chapters

- Pages go to a hidden `.tmp-` folder. A chapter is moved into place in one step when every page is there, then
  listed in `manga.json`, which is also replaced in one step. Only listed chapters count as saved.
- Each page is decoded (small) before it is written, so error pages and cut-off files are refused. Formats the Android
  version cannot decode (AVIF before 12, JPEG XL) are taken by their header.
- A cover is stored only when it is a whole picture of at most 10 MB and 8000 pixels a side.
- Pages and `manga.json` are forced to disk before they count, so losing power cannot leave empty files behind.
- At start, temp folders and folders a crash left unlisted are deleted (`ownsRoot`; desktop never deletes what it
  did not create). A folder whose `manga.json` cannot be read is left alone.

## Where chapters are, and what that costs

Chapters are in `filesDir/downloads`, the app's private storage. No permission is needed, other apps cannot see what
the user reads, and the gallery does not fill with pages. The price: **uninstalling the app, or clearing its storage,
deletes every saved chapter**, and the files cannot be browsed or copied with a file manager. Nothing is
backed up or moved to a new phone (`allowBackup=false` and the data extraction rules), because a backup would
contain what the user reads and gigabytes of pictures that can be fetched again. A folder picker is out of scope
(PLAN.md).

The queue file lists only work left to do. Finished and cancelled items are never written: it is not a history.

## Checking it

Unit tests: `./gradlew :library:test :android:app:testDebugUnitTest --tests 'shiori.android.downloads.*'`

On an emulator (never a personal device: it clears the app, fills the disk and reboots):

```sh
./gradlew :android:app:assembleDebug
scripts/android-downloads-check.sh emulator-5580
```

It serves a misbehaving source from the computer, drives a debug build through `DownloadCheckReceiver` (debug builds
only), and after every step checks each saved page byte for byte.
