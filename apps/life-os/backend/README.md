# LIFE OS – שרת העוזר (רשות)

האפליקציה עובדת בלי שרת: העוזר המקומי (`domain/Assistant.kt`) עונה על המידע שבטלפון.
השרת הזה מוסיף עוזר חכם יותר (Claude) **בלי לשים מפתח API בתוך האפליקציה**.

## החוזה

`POST https://<project>.supabase.co/functions/v1/assistant`

בקשה:
```json
{ "message": "תכנן לי את מחר", "context": { "now": "...", "timezone": "Asia/Jerusalem", "events": [], "openTasks": [], "month": {}, "goals": [] } }
```
תשובה:
```json
{ "reply": "טקסט", "actions": [ { "type": "create_task", "summary": "משימה חדשה: ...", "payload": { "title": "...", "date": "2026-12-21" } } ] }
```
- סוגי פעולות: `create_task` (title, date?, time?), `create_reminder` (title, date, time), `create_event` (title, start, end במילישניות).
- האפליקציה מתעלמת מכל סוג אחר, ושומרת כל פעולה במצב **מחכה לאישור**. שום דבר לא מתבצע בלי לחיצה על "אישור וביצוע".
- `context` כולל רק את השבוע הקרוב, עד 50 משימות פתוחות, סכומי החודש לפי קטגוריה ויעדים. לא נשלחים מסמכים, אנשי קשר או תאריכים אישיים.

## הקמה (פעם אחת)
1. יוצרים פרויקט ב־Supabase ומתקינים את ה־CLI.
2. מתחברים עם `ant auth login` (או יוצרים מפתח API ב־Console של Anthropic) ושומרים אותו כסוד בשרת:
   `supabase secrets set ANTHROPIC_API_KEY=...`
3. `supabase functions deploy assistant --no-verify-jwt` מתוך התיקייה `backend/`.
4. באפליקציה: הגדרות ← "כתובת שרת עוזר AI" ← `https://<project>.supabase.co/functions/v1` (האפליקציה מוסיפה `/assistant`).

> כרגע הפונקציה פתוחה לכל מי שיודע את הכתובת (`--no-verify-jwt`). לפני שימוש אמיתי מוסיפים אימות: Supabase Auth באפליקציה ושליחת JWT, או לפחות סוד משותף בכותרת. מפורט ב־`docs/TODO.md`.

הפונקציה לא נבדקה מול השרת (אין כאן מפתח), אבל היא קטנה ומבוססת על ה־SDK הרשמי.
