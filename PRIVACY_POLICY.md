# Monolite — Privacy Policy

**Last updated:** December 21, 2026  
**App package:** `com.aistudio.monolite.kxmzpq`

Monolite is designed to work **completely offline**. We do **not** operate a backend server, do **not** show ads, do **not** include analytics or tracking SDKs, and do **not** collect, transmit, or sell personal data.

## 1. Data Stored On Your Device
All data you create in Monolite stays exclusively in your device's private app storage (Room database, SharedPreferences, and internal app files):
- Routines, folders, tasks, habits, XP logs, goals, budgets, and routine photos you choose via the Android Photo Picker.
- App and website blocking rules you configure.
- Focus timer, allowance, alarm tone, and white/brown noise preferences.

If you enable Android device backup, Android may back up your local app data according to your system Google Drive / device-transfer settings.

## 2. Permissions & Sensitive APIs Used
- **Accessibility Service (`BIND_ACCESSIBILITY_SERVICE`)**: Used **only** after you read our in-app prominent disclosure and explicitly enable it in Android Settings. It detects:
  - Foreground package names for apps you choose to lock.
  - Only the address bar URL node in supported browsers so Monolite can enforce domains you block and accurately pause/resume timed unlock passes.
  - Monolite **never** reads passwords, messages, web page body text, keystrokes, or financial data, and sends **zero** data off-device.
- **Notifications (`POST_NOTIFICATIONS`)**: Used to show Pomodoro timer completion alerts and recovery notices.
- **Exact Alarms (`SCHEDULE_EXACT_ALARM`) & Full-Screen Intent (`USE_FULL_SCREEN_INTENT`)**: Used to trigger Pomodoro focus/rest completion alarms reliably on time, including on the lock screen.
- **Boot Completed (`RECEIVE_BOOT_COMPLETED`), Vibrate (`VIBRATE`), Wake Lock (`WAKE_LOCK`)**: Used to restore scheduled Pomodoro alarms after reboot/time changes and play alarm haptics cleanly.
- **No Internet Permission**: Monolite does **not** request `INTERNET` or `ACCESS_NETWORK_STATE`.

## 3. Data Deletion
You can delete individual items inside the app at any time. Clearing Monolite's storage in Android Settings or uninstalling the app permanently removes all locally stored data from your device.

## 4. Children's Privacy
Monolite does not knowingly collect any personal information from anyone, including children under 13.

## 5. Contact
Replace this placeholder with your public support email before publishing on Google Play:  
**Support email:** `support@example.com`
