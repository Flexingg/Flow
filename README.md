# Flow: a lightweight tasks & calendar app for Android

**Flow** is a fast, lightweight to-do and calendar app for Android built with **Kotlin** and **Jetpack Compose**, designed in **OPPO's ColorOS 17 "Living Flow / Fluid Design"** language.

## Highlights

- **Fast & Lightweight**:
  - Instant cold start (no splash screen delay), zero idle background GPU animations, off-main-thread list/agenda evaluation, and R8 code + resource shrinking for release builds.
  - Focused purely on **Tasks** and **Calendar** — no Goals, Health Connect, App Usage, or Shizuku overhead.
- **ColorOS 17 Living Flow UI**:
  - **Luminous Effect**: Restrained frosted glass (`glass.thin`, `glass.regular`, `glass.thick`), vertical gradient **Contour Glow** inner strokes, **Touch Glow** pointer-following highlights, and **Progressive Blur** ramps under floating bars.
  - **Fluid Motion**: Floating glass island navigation bar with horizontal drag-to-switch between **Tasks** and **Calendar**, spring-morphing inner indicator pill, and a detached circular glass `+` Quick-Capture button.
  - **Accessibility Guardrails**: Built-in toggles in Settings for **Reduce Transparency**, **Reduce Motion**, **Increased Contrast**, **Dynamic Color**, and **Light Flow / Dark OLED** modes.
- **Tasks & Calendar**:
  - **Tasks** tab organized by due date: Overdue, Today, Upcoming (by day), No date, and Done today.
  - **Quick Capture** with smart text ("pay rent friday", "gym every monday", "call mom tomorrow !flag", "pack // passport // charger" for subtasks), voice capture, and multi-line batch add.
  - **Calendar** tab with device-calendar and `.ics` import and inline event check-offs.

## Home Screen Widgets

All widgets use native Android `RemoteViews` with Material You dynamic color tokens (Android 12+) and day/night adaptive surfaces — zero bitmap rendering overhead and crisp touch targets at any widget size:

- **Flow Tasks** (`FlowGlassWidgetProvider`): Adaptive 1–5 row task list with 1-tap check-off from the home screen, overdue/today status pills, and `+` Quick Capture.
- **Flow Calendar** (`FlowCalendarWidgetProvider`): Today's agenda (calendar events with calendar colors and "Now" highlight + due/overdue tasks) with 1-tap check-off. Agenda logic lives in `widget/agenda/CalendarAgenda.kt` (unit-tested).
- **AI Coach** (`FlowCoachWidgetProvider`): Optional bring-your-own-key LLM persona card (completely dormant at zero cost when disabled).

### In launcher widgets (Omalauncher)

Launchers can show your tasks in widgets of their own. In [Omalauncher](https://github.com/Flexingg/omalauncher), a widget reads them with `source fl = android.app("com.flow.randall")`, and the launcher ships `examples/flow.owl` as a starting point. It reads Flow's own database on the phone: no account, cloud sync or network.

No launcher can read anything until you allow it. The first time one asks, it shows up in **Settings → Launchers**; turn it on there (`flow://settings` opens Settings). Flow has no app lock, so a launcher you allowed always gets the summary. Launchers showing it are told to read it again whenever a task or event changes, from the app, its widgets, quick add or sync.

What a launcher gets (`fl.data`), version 1. Dates are the phone's local `YYYY-MM-DD`; times are Unix seconds:

| field | |
|---|---|
| `v` | `1` |
| `date` | today, the day the counts are for |
| `open` | open tasks in all |
| `overdue`, `today`, `upcoming`, `noDate` | open tasks by section, as the Tasks tab groups them |
| `flagged` | open flagged tasks |
| `doneToday` | tasks checked off today |
| `eventsToday`, `eventsDone` | today's events in Flow's calendar, and how many are checked off |
| `progress` | today's ring in the app, 0 to 1: tasks done today and events checked off, of today's and overdue tasks, those done today and today's events |
| `tasks` | up to 20 open tasks, overdue first, then today, upcoming and those without a date: `{id, title, due, when, overdue, flagged, recurring, subtasks, subtasksDone}`. `due` is the date or null; `when` the label the app shows, like `Today`, `Tomorrow`, `2d overdue`, or null |
| `events` | up to 20 of today's events, all-day first: `{title, start, end, allDay, done, color, calendar, location}`; `color` is `#rrggbb` |
| `links` | `flow://` links for a widget's taps: `tasks`, `calendar`, `add` (Quick Capture), `voice`, `settings` |

The provider also gives `updated`, when a task or event last changed. Fields are only ever added. It's served by `LauncherDataProvider` (authority `com.flow.randall.omalauncher`), following Omalauncher's `docs/APP_DATA.md`.
