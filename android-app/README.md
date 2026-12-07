# Fatema Bill Pad for Android

This standalone Android Studio project is included in the Fatema Bill / Memo Pad project.
It is a native app with no WebView or server connection, branded with the MFSC logo for MST Fatema Sewing Corner.

The app includes first-run account setup and sign-in, optional manual bill/challan and quotation numbers,
saved-document lists with search and date filters, summary cards, customer and item
description/brand autocomplete, customer/address management, and an authenticated
password-change screen,
create/edit/delete, item units and live totals, amount-in-words,
document previews, a slide-out navigation drawer with bill/quotation shortcuts, back
navigation, Letter-size bill/challan/quotation PDFs matching the web app's original
bill template, saved to the device's Downloads folder with a completion
toast and Android notification, and Android printing. The printable preview and PDF
share the original template image and web field positions, replacing the template's
document-specific fields with saved data. The launcher icon and in-app branding use
the MFSC mark from that same template.

The navigation drawer also includes SQLite backup and restore. Backups are saved or
selected through Android's document picker; restore checks SQLite integrity and the
expected app tables before replacing local data, then requires signing in again.
App backups are not compatible with web-app backups.

Android data is held in its own on-device SQLite database and does not sync with the PHP
web app's SQLite database. The web app continues to use Fatema's original printed bill template.

Open the `android-app` directory in Android Studio and build the `app` configuration.
Open `mockup.html` in a browser to preview the clickable Android UI design. The mockup uses demo-only data and does not change the app's local database.

## Build APKs with GitHub Actions

1. Push this project, including `.github/workflows/android-apk.yml`, to a GitHub repository.
2. Obtain a PKCS#12 signing keystore (`.p12`) and its password. Android Studio's `keytool` or a JDK can generate one, but Java is not required on your computer to run the GitHub build. Keep the keystore and password backed up securely; updates must use the same signing key.
3. Convert the keystore to Base64 locally with PowerShell:
   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\mfsc-release.p12"))
   ```
4. Add these repository Actions secrets under **Settings → Secrets and variables → Actions**: `ANDROID_KEYSTORE_BASE64` (the Base64 output), `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` (the alias provided with the key), and `ANDROID_KEY_PASSWORD` (for this PKCS#12 setup, use the same password as the keystore).
5. Open **Actions → Build Android APK → Run workflow**. The workflow always builds a debug APK; when all four signing secrets are configured, it also builds a signed release APK with a version code that increases on each workflow run.
6. Download **Fatema-Bill-Pad-signed-release-apk** to install/share the signed build, or **Fatema-Bill-Pad-debug-apk** for testing. Without the signing secrets, only the debug artifact is generated.

Never commit the keystore or passwords, or send them in chat.
