# App troubleshooting

## The mobile app crashes on sign-in

If the app closes right after signing in, it is usually caused by an outdated version or by stale cached data from before an update.

1. Update the app to the latest version from the App Store or Google Play.
2. **iOS:** delete the app and install it again. iOS has no option to clear the cache, and reinstalling does not delete any account data.
3. **Android:** Settings → Apps → our app → Storage → Clear cache. If that does not help, also clear the storage.
4. Restart the phone.

The current app needs **iOS 16** or later, or **Android 10** or later. If the crash continues on a supported version, collect the phone model, the operating system version and the app version (shown on the sign-in screen). Then escalate to the mobile team as a bug.

## CSV export contains only headers

An export with column headers but no rows means that no records matched the export filters. Check, in this order:

1. **Date range:** the export uses the date range selected on the page, which defaults to the **last 7 days**, not "all time".
2. **Filters:** filters that are active on the list view are applied to the export too.
3. **Permissions:** members with the Viewer role can only export records they are allowed to see.
4. **Time zone:** the date range uses the time zone of the workspace, not of the user's computer. Records near midnight can fall outside the range.

Exports are limited to **100,000 rows**. Larger exports should be split by date range.

## Weekly report totals don't match the daily numbers

Weekly reports group days into weeks from **Monday to Sunday** in the **workspace time zone**. Daily views use the **viewer's local time zone**. When these differ, records near midnight are counted on a different day, so the two views can disagree slightly for the first and last day of a week.

To compare like with like, set your personal time zone to match the workspace's (**Settings → Profile → Time zone**). Data imported after a report was generated appears after the nightly refresh at 02:00 workspace time. If the totals still differ by more than a rounding amount after that, escalate it to engineering as a data bug, with screenshots of both views.

## Collecting information for a bug report

For any bug that is escalated, include the steps to reproduce it, what the customer expected, what happened instead, the time it happened (with its time zone), the browser or app version, and screenshots. Never include passwords or full payment details.
