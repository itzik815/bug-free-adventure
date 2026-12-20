# LIFE OS

אפליקציית אנדרואיד לניהול החיים והעסק במקום אחד: לוח שנה עברי ולועזי, משימות, כספים, עסק, יעדים, קניות, מסמכים, תזכורות, זמני היום ועוזר.
כל המידע נשמר רק בטלפון. האפליקציה עובדת בלי אינטרנט.

## התקנה בטלפון
1. מורידים את `lifeos-1.0.0.apk` לטלפון.
2. פותחים אותו ומאשרים "התקנה ממקור לא ידוע".
3. בפתיחה הראשונה: שם, עיר (לזמני השבת) ואישור התראות.

## בנייה
```
cd apps/life-os
./gradlew :core:jewish:test :app:testDebugUnitTest :app:assembleRelease
```
דרוש JDK 21 ו־Android SDK עם `platforms;android-37.2`. ה־APK נוצר ב־`app/build/outputs/apk/release/`.

## מבנה
- `core/jewish` – מודול Kotlin טהור: תאריך עברי, חגים, פרשות, עומר, ימים לאומיים, זמנים, ימי הולדת ויארצייט. נבדק מול Hebcal.
- `app` – האפליקציה (Compose, Room, DataStore, WorkManager, AlarmManager).
- `backend` – שרת רשות לעוזר AI (Supabase Edge Function).
- `docs` – PRD, ארכיטקטורה, אבטחה, סטטוס ומשימות פתוחות.
