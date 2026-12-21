# Monolite — Public Release & Google Play Checklist

## 1. Release Signing (Required Before Publishing)
1. Generate a private upload keystore (keep it backed up securely; **never** commit it to git):
   ```bash
   keytool -genkeypair -v -keystore my-upload-key.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   ```
2. Export signing credentials as environment variables and build the signed release AAB (for Google Play) or APK (for direct install):
   ```bash
   export KEYSTORE_PATH=/path/to/my-upload-key.jks
   export STORE_PASSWORD='your-store-password'
   export KEY_PASSWORD='your-key-password'
   ./gradlew :app:bundleRelease   # Google Play (.aab)
   ./gradlew :app:assembleRelease # Direct distribution (.apk)
   ```
3. Install the signed release APK on a real phone and smoke-test:
   - Launch, create routine/task, attach a photo via Photo Picker.
   - Pomodoro focus & rest alarms (locked screen, Doze, reboot).
   - Accessibility Disclosure dialog → enable Focus Shield → app blocking & browser website blocking.
   - Rapid taps on Spend buttons & Close site button.

## 2. Google Play Console Declarations
- **Data Safety:** Select **No data collected** and **No data shared** (app requests no `INTERNET` permission).
- **Privacy Policy URL:** Host `PRIVACY_POLICY.md` (after updating the support email) on a public HTTPS page and link it in Play Console.
- **Accessibility API Declaration:**
  - Core purpose: User-configured distraction blocking (app locking + browser address-bar website blocking).
  - Highlight the in-app **Focus Shield Accessibility Disclosure** dialog shown before opening Accessibility Settings.
  - Record a short screen video showing the disclosure dialog → Settings toggle → app/website block screen working.
- **Exact Alarm & Full-Screen Intent:** Declare core Pomodoro alarm/timer functionality requiring timely completion alerts.
- **Store Listing Assets:** App icon (512×512 PNG), feature graphic (1024×500), and 2–8 phone screenshots.

## 3. Physical-Device OEM QA
Test background persistence, Focus Shield, and alarms on at least:
- Stock Android / Pixel (Android 13–16)
- Samsung One UI (Battery → Unrestricted)
- Xiaomi HyperOS / MIUI (Autostart + Lock in Recents)
- OPPO / realme / Vivo / OnePlus (if targeting those markets)

## 4. Known Historical Item
- **Room migrations v1–v3 → v4 (`#32`)** are not present because historical schema JSONs for v1–v3 are not in the repository. Migrations **v4 → v12** are complete and tested. Brand-new public installs (`versionCode = 1`) are unaffected.
