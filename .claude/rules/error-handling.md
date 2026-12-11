---
paths:
  - "src/main/java/**/controls/**"
  - "src/main/java/**/service/**"
  - "src/main/java/**/util/DialogHelper*"
  - "src/main/java/**/FxtGui*"
---

# Error handling: what the user sees, what the telemetry gets

- **Words for every failure:** `service/ErrorExplanations.explain(t)` → `Explanation(kind, what, remedy, detail,
  userInput)` (network via `NetworkErrors`, file denied/missing/exists/in use/disk full/read-only, encoding, not
  well-formed with line/column, processor code via `QueryErrorHints`, out of memory, stack overflow, internal).
  Never show `e.getMessage()` / `"ERROR: " + …` / a class name; texts name at most a file name (no folders).
- **Show a failure:** `DialogHelper.showFailure(title, whatHappened, cause[, reportError])` (explanation + technical
  details + "Send error report…"); `PanelStatus.failure(label, title, whatHappened, cause)` for panels;
  `showActionError(…, remedy=null, Throwable)` takes the remedy from the explanation. A failure of the user's input
  (`QueryFailure.classify` = INVALID_INPUT) is never reported as an app error (`reportUnlessUserInput`).
- **Unexpected failures** (uncaught, failed background task, `Telemetry.reportUnexpected`) go to
  `Telemetry.notifyUnexpected` → `controls/shell/UnexpectedErrorNotifier` (installed by `UnifiedShellView`): a
  toast (`ToastNotification.notice`) with Details / Send error report / Memory settings, once per `ErrorSignature`
  hash and session, ≤ 3 a minute, nothing under `fxt.suppressErrorDialogs`.
- **Background work:** pools only via `ErrorReportingThreadPoolExecutor.fixed/cached/scheduled` (reports failed
  `submit()` tasks and notifies); a plain `Executors.new…` pool needs the comment `futures read by the caller` on
  the line before (`ExecutorGuardTest`). `CompletableFuture` chains end in `Telemetry.whenComplete(where)`.
- **Logging:** pass the exception as the last argument (`logger.warn("…", x, e)`), never only `e.getMessage()` -
  the log bridge (`TelemetryLogAppender`) needs the throwable. `ErrorHandlingRatchetTest` counts message-only
  logs and raw exception text in `controls/**`; the numbers may only go down - lower the baselines when you fix
  places.
- **Memory:** `app/MemoryReserve` (8 MB, released first by `Telemetry.setOutOfMemoryHook` for any reported
  `OutOfMemoryError`, taken again after the heap recovered). Error reports that fail are counted
  (`app_exit` `errors_lost`).
- **Crash reasons:** `SessionMarker.setState` (`frozen` from `FxStallWatchdog`, `oom` from the reserve,
  `terminated` from a shutdown hook; activity `online_lookup` via `noteSessionActivity` from `IdentifierCheck.observed`,
  written only while no state is set) → `prev_session_crashed` `meta.reason` (`frozen|oom|jvm_crash|online_lookup|unknown`) or
  `prev_session_ended` `os_terminated`.
- **Dialog telemetry key:** `DialogHelper.dialogWhere(title)` = `dialog.<English bundle text>`, `dialog.other` for
  titles built in code (`I18n.englishIfKnown`).
- Try it: `./gradlew run` with `-Dfxt.debug.failOn=npe|oom|so|task` (fails 5 s after the start).
