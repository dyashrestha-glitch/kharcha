# Kharcha

An expense tracker for Android. It reads bank SMS and payment notifications on the phone, adds the payments it understands, and asks about the rest.

## Get the app on your phone

### 1. Put this folder on GitHub (once)

1. On github.com, create a new **private** repository named `kharcha`. Leave every "add a file" option off.
2. In the new repository, open **Settings → Secrets and variables → Actions → New repository secret**.
   - Name: `SIGNING_KEY`
   - Secret: the whole text of `SIGNING_KEY.txt` from the `kharcha-signing-key` folder
3. Go back to the **Code** tab and choose **uploading an existing file**.
4. In Finder, open this folder and press **Command + Shift + .** (full stop) so the hidden `.github` folder appears.
5. Select everything inside the folder, drag it onto the GitHub page, wait for the list to finish, then choose **Commit changes**.

### 2. Wait for the build

Open the **Actions** tab. A green tick means the app is ready. A red cross means it failed: open it to see why.

### 3. Install it

1. On the phone, open the repository in the browser, signed in to GitHub, and go to **Releases**.
2. Tap **Kharcha.apk**, open it, and allow your browser to install apps if Android asks.
3. In Kharcha, tap **Add payments from bank SMS**.
4. If Android blocks the SMS permission: phone **Settings → Apps → Kharcha → three dots → Allow restricted settings**, then **Permissions → SMS → Allow**.
5. For eSewa and banks that only send notifications: **menu → Bank messages → Notifications → Turn on**, then switch on Kharcha on the page that opens.

### 4. Bring your old entries

In the old Kharcha: **Reports → Save backup file**. In the new app: **Upload your backup** on Home (later, it is in the **menu**, the three lines at the top).
You can also upload a spreadsheet saved as CSV; see `backup-template.csv` for the columns.
Do this before turning on bank SMS, and keep the old app until your balances look right.

## Updating later

Upload the changed files again. GitHub builds a new version; install it over the old one and your entries stay.

## Keep the signing key safe

Android only accepts an update signed with the same key. Keep a copy of the `kharcha-signing-key` folder somewhere safe, and never upload it to the repository. Without it you would have to uninstall the app, which deletes its entries, to install a new version.

## Privacy

The app reads SMS, and notifications if you switch that on. From notifications it keeps only ones that look like a payment, never chats or emails, and forgets them once read. It has no internet permission, so nothing it reads can leave the phone. Entries are stored only on the phone, so save a backup file now and then.

## The app icon's mood

The pot on the home screen is happy, calm or worried, depending on how this month is going. It updates when you leave Kharcha, so open the app now and then to keep it current.

- **With budgets set:** happy while you are on pace, calm when you are spending fast, worried when you go over.
- **Without budgets:** happy when at least a fifth of this month's income is left, calm when less is left, worried when you spend more than you earned.
- **No budgets and no income yet:** happy unless you have spent over 10% more than by this day last month, then calm.

## Credits

Category pictures are from Microsoft's [Fluent Emoji](https://github.com/microsoft/fluentui-emoji), with softened colours (MIT licence, see `fluent-emoji-license.txt`). Bank and wallet logos belong to their owners and are only there to help you recognise your accounts.
