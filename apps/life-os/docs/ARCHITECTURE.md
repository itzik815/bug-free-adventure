# ארכיטקטורה

## מודולים
- **`:core:jewish`** (Kotlin/JVM 17, בלי אנדרואיד) – מעל ספריית KosherJava Zmanim 3.1.0:
  - `HebrewDate`, `HebrewFormat` – המרה ועיצוב בעברית (י״ד באדר ב׳ תשפ״ו).
  - `JewishCalendarEngine` – חגים, חוה״מ, ר״ח, צומות (כולל נדחה/מוקדם), חנוכה, פורים ושושן פורים, פרשה, עומר, ימי זיכרון ועצמאות וימים לאומיים עם כללי הדחייה (ארץ ישראל / חו״ל).
  - `ZmanimEngine` – זמני היום לפי שיטה, הדלקת נרות, צאת שבת, תחילת וסוף צום; `HebrewNow` – התאריך העברי מתחלף בשקיעה.
  - `Anniversaries` – ימי הולדת ויארצייט לפי Calendrical Calculations (כמו Hebcal).
  - `Places` – 33 ערים בישראל ו־14 בחו״ל עם מנהג הדלקת נרות.
- **`:app`** – Compose + Material 3, RTL כפוי, גופני Heebo ו־Rubik.

## שכבות באפליקציה
- `data/` – Room (`LifeDatabase`, 17 טבלאות), DataStore להגדרות, `SnapshotSource` (Flow אחד שמאחד את כל הנתונים לעוזר, להמלצות ולסיכומים).
- `domain/` – לוגיקה טהורה שנבדקת ביחידה: `Money` (אגורות), `Conflicts`, `FinanceStats`, `Recurrence`, `Assistant` + `HebrewWhen`, `Insights`, `Summaries`, `JewishReminderPlanner`.
- `notifications/` – `ReminderScheduler` מתכנן 8 ימים קדימה ומתזמן ב־AlarmManager (מדויק); `MaintenanceWorker` כל 12 שעות; אתחול מחדש אחרי הפעלה, שינוי שעה ואזור זמן; `ShabbatQuiet` מזיז התראות לצאת שבת.
- מסכים לפי תחום (`calendar/`, `tasks/`, `finance/`...). מסכים פשוטים קוראים Flow ישירות מה־container (`ui/Data.kt`), הלוח משתמש ב־ViewModel.
- `integrations/` – יומן הטלפון (CalendarContract, קריאה בלבד), מיקום גס (LocationManager).
- `ai/` – `AssistantEngine`: שולח לשרת אם הוגדר, אחרת עוזר מקומי; שומר פעולות במצב PENDING ומבצע רק באישור.

## נתונים
כסף באגורות (Long), תאריכים כ־epochDay, רגעים כמילישניות. מיגרציות Room: הסכמה נשמרת ב־`app/schemas`.

## בדיקות
- `core:jewish`: חגים, פרשות ועומר מול Hebcal על כל יום ב־2024–2035 (ישראל וחו״ל); זמנים מול Hebcal ב־6 ערים כולל מעברי שעון (סטייה מקסימלית 31 שניות); 210 מקרי יום הולדת ויארצייט.
- `app`: כסף, התנגשויות, חזרתיות (כולל שעון קיץ), כספים, פענוח עברית של העוזר, תזכורות יהודיות, חלונות שבת וחג, שקט בשבת.

## שרת העוזר
ראו `backend/README.md`. החוזה: `POST {url}/assistant` עם `{message, context}` ← `{reply, actions[]}`.
