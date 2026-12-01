# Calendar Reminders (Android)

Pick an event from your Google Calendar and type the reminders you want, such as "popup 9am the day before and an email a week before". Claude turns the words into a list of reminders, and the app shows you them before and after. Nothing changes until you tap **Confirm**.

- **What it changes:** one event's reminders. For a repeating event, either the one occurrence you picked or the whole series, depending on your words; if they don't say, Claude asks.
- **How it reaches your calendar:** through the phone's own calendar storage (Android's `CalendarContract`), which Google's sync keeps in step. There's no Google sign-in. A change reaches Google at the phone's next sync: when tested, sometimes 2 to 3 minutes, sometimes over 10.
- **What it sends Claude:** the event's title, times, whether it repeats (and how), its current reminders, the date and time now, and what you type. Nothing else from your calendar. Claude can't edit the calendar; the app does the saving.

## The button in Google Calendar

With it switched on, opening an event in the Google Calendar app shows a translucent bell, bottom right. Tapping it opens this app's page for that event, over Google Calendar; Back, or saving, goes back there.

- **To switch it on:** Settings in this app, then **Open accessibility settings**, then turn on **Calendar Reminders button**. If Android calls it a restricted setting, open this app's info page, choose the menu, then **Allow restricted settings**, and try again.
- **What it sees:** it's an accessibility service that hears from Google Calendar only, and reads the open event's title, time and calendar name. While the bell shows, it also checks which app is in front, to take the bell down. Nothing is stored, or sent anywhere, until you ask Claude.
- **How it finds the event:** Google Calendar's screen has no event id, so it's matched by title, time and calendar. If several fit, you pick; if none does, you can open the app's own list.
- It depends on the layout of Google Calendar's event screen: an update to that app could stop the bell showing.

## What Google Calendar allows

- A popup or an email, 0 minutes to 4 weeks before the start, and at most 5 reminders on an event. Anything else is refused, and the app says why.
- **All-day events** count from midnight at the start of the day. A time on the day itself ("9am on the day") works through the phone's storage, though Google's public API can't express it.
- When you give an event reminders, its calendar's default reminders are switched off for it.
- You can set reminders on other people's events, but a calendar you can only read may not keep them; the preview says so.
- "This and all following" isn't supported: it would mean splitting the series in two.
- Changing a series leaves occurrences you've changed separately alone on the phone, but Google then replaces their reminders with the series' when it syncs (3 of 3 when tested). The preview says how many there are.

## Build and install

- Needs JDK 17 or later (Android Studio's bundled one works) and the Android SDK with platform 36.
- Libraries come from Gradle: the Anthropic Java SDK (`com.anthropic:anthropic-java`), Jetpack Compose, and DataStore. There's nothing else to install.

```bash
./gradlew assembleDebug
```

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

- Open the app and allow calendar access, then go to **Settings** and enter an Anthropic API key. Use a key made for this app with a monthly spend limit set in the Anthropic Console.
- The key is encrypted with a key held in the phone's secure keystore. It's never logged, and it isn't in backups.

## Cost

Each request is about 1,000 to 2,000 tokens on Claude Opus 5.5, at low effort: roughly 1 to 2 cents. A clarifying question costs a second request.

## Tests

The tests cover time conversion (over clock changes), the limits, reading Claude's answers from saved samples, the request's steps and the encrypted key, with no API call made:

```bash
./gradlew testDebugUnitTest
```

Lint, and everything CI runs:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

## How it's put together

- `calendar/`: the phone's calendars (`CalendarStore`), with its rows read and written in `CalendarRows`.
- `reminders/`: the rules and time conversion (`ReminderRules`), the words (`ReminderText`) and a request's steps from typing to saving (`RequestFlow`).
- `claude/`: the prompt, the answer's structure and the call. The prompt and schema have golden copies in `app/src/test/resources/golden`; a test fails if one changes without the other.
- `spot/`: the button over Google Calendar, and matching what its screen shows to an event.
- `data/`: the encrypted key.
- `ui/`: the screens.

### Debug command

Debug builds can take an API key from a PC instead of the Settings screen: push it to `files/key.txt` with `run-as`, then

```bash
adb shell am start -n com.thomaswcode.calendarreminders/.debug.CommandActivity --es cmd key-import
```

The key is moved into the encrypted settings and the file deleted. Only the adb shell can start this.
