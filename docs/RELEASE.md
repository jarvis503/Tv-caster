# Building & Signing TV Caster via GitHub Actions

This guide explains how to build a signed APK in GitHub without keeping your signing key inside the repository.

**Important:** Never commit `.keystore` or `.jks` files to Git. They are already listed in `.gitignore`.

---

## 1. Create a Release Keystore (one-time)

Run `keytool` (included with JDK 17):

```bash
keytool -genkey -v -keystore tvcaster-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias tvcaster
```

You will be asked to enter:
- A **keystore password** (remember this as `KEYSTORE_PASSWORD`)
- Your name/organization details (any values are fine for personal builds)
- A **key password** (you can press Enter to reuse the keystore password, or set a separate `KEY_PASSWORD`)

Keep `tvcaster-release.jks` backed up safely outside the project folder.

---

## 2. Convert the Keystore to Base64

### Windows (PowerShell)
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("tvcaster-release.jks")) | Set-Clipboard
```
This copies the single-line base64 string straight to your clipboard.

### macOS
```bash
base64 -i tvcaster-release.jks | pbcopy
```

### Linux
```bash
base64 -w 0 tvcaster-release.jks
```

---

## 3. Add the Four Secrets on GitHub

1. Open your GitHub repository -> **Settings** -> **Secrets and variables** -> **Actions**.
2. Click **New repository secret** and add these exact four secrets:
   - `KEYSTORE_BASE64`: the base64 string from Step 2
   - `KEYSTORE_PASSWORD`: your keystore password
   - `KEY_ALIAS`: `tvcaster` (or whatever alias you passed to `-alias`)
   - `KEY_PASSWORD`: your key password

*(If you skip adding these secrets, GitHub Actions still succeeds and builds `assembleDebug` instead.)*

---

## 4. Create the GitHub Repo and Push This Folder

Inside `c:\Users\yadav\OneDrive\Desktop\Caster`:

```bash
git init
git add .
git commit -m "Initial TV Caster project"
git branch -M main
git remote add origin https://github.com/YOUR_USERNAME/TVCaster.git
git push -u origin main
```

---

## 5. Download and Install the APK

1. Open your repository on GitHub and click the **Actions** tab.
2. Click the latest **TV Caster APK** workflow run.
3. Scroll to the bottom under **Artifacts** and download **TVCaster-apk**.
4. Unzip the downloaded file on your phone (or transfer `app-release.apk` / `app-debug.apk` to your phone via USB).
5. Tap the `.apk` file on Android and allow **Install unknown apps** when prompted.
