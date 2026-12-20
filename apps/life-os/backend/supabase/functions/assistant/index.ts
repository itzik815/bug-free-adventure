// LIFE OS assistant server — Supabase Edge Function (Deno).
// POST /assistant  {"message": string, "context": {...}}  ->  {"reply": string, "actions": [{type, summary, payload}]}
// The server only PROPOSES actions. The phone shows each one as "waiting for approval" and runs it only after the user taps approve.
// The Anthropic key lives here as a secret (ANTHROPIC_API_KEY), never in the app.
import Anthropic from "npm:@anthropic-ai/sdk";

const client = new Anthropic(); // reads ANTHROPIC_API_KEY

const KNOWN = ["create_task", "create_reminder", "create_event"] as const;

const SYSTEM = `אתה העוזר של אפליקציית LIFE OS. עונים בעברית טבעית, קצרה וישירה.
יש לך סיכום של המידע של המשתמש: אירועים לשבוע הקרוב, משימות פתוחות, הוצאות החודש (באגורות; 100 אגורות = ₪1) ויעדים.
אל תמציא נתונים שלא מופיעים בסיכום. אם חסר מידע, תגיד את זה.
אפשר להציע פעולות רק מהסוגים create_task, create_reminder, create_event. הצעה היא לא ביצוע: המשתמש יאשר אותה באפליקציה.
לכל פעולה: summary בעברית שמתאר בדיוק מה ייווצר.
create_task: title, date (YYYY-MM-DD או ריק), time (HH:MM או ריק).
create_reminder: title, date (YYYY-MM-DD), time (HH:MM).
create_event: title, start ו-end כמילישניות epoch כמחרוזת, לפי אזור הזמן שבסיכום.
שדות שלא רלוונטיים: מחרוזת ריקה. אם לא צריך פעולה, actions ריק.`;

const schema = {
  type: "object",
  additionalProperties: false,
  required: ["reply", "actions"],
  properties: {
    reply: { type: "string" },
    actions: {
      type: "array",
      items: {
        type: "object",
        additionalProperties: false,
        required: ["type", "summary", "title", "date", "time", "start", "end"],
        properties: {
          type: { type: "string", enum: [...KNOWN] },
          summary: { type: "string" },
          title: { type: "string" },
          date: { type: "string" },
          time: { type: "string" },
          start: { type: "string" },
          end: { type: "string" },
        },
      },
    },
  },
};

type RawAction = { type: string; summary: string; title: string; date: string; time: string; start: string; end: string };

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json; charset=utf-8" } });
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "POST only" }, 405);
  let input: { message?: unknown; context?: unknown };
  try { input = await req.json(); } catch { return json({ error: "invalid JSON" }, 400); }
  const message = typeof input.message === "string" ? input.message.slice(0, 4000) : "";
  if (!message) return json({ error: "message is required" }, 400);

  const response = await client.beta.messages.create({
    model: "claude-opus-5-5",
    max_tokens: 16000,
    // Server-side fallback: if the model declines for a policy reason, the API retries on a fallback model.
    betas: ["server-side-fallback-2026-07-01"],
    fallbacks: "default",
    output_config: { effort: "low", format: { type: "json_schema", schema } },
    system: SYSTEM,
    messages: [{
      role: "user",
      content: `סיכום המידע של המשתמש (JSON):\n${JSON.stringify(input.context ?? {})}\n\nההודעה של המשתמש:\n${message}`,
    }],
  });

  if (response.stop_reason === "refusal") return json({ reply: "אני לא יכול לעזור בבקשה הזו.", actions: [] });
  const text = response.content.filter((b) => b.type === "text").map((b) => (b as { text: string }).text).join("");
  let parsed: { reply: string; actions: RawAction[] };
  try { parsed = JSON.parse(text); } catch { return json({ reply: "לא הצלחתי לנסח תשובה. אפשר לנסות שוב.", actions: [] }); }

  const actions = (parsed.actions ?? [])
    .filter((a) => (KNOWN as readonly string[]).includes(a.type) && a.title?.trim())
    .map((a) => {
      const payload: Record<string, string> = {};
      for (const k of ["title", "date", "time", "start", "end"] as const) if (a[k]?.trim()) payload[k] = a[k].trim();
      return { type: a.type, summary: a.summary, payload };
    });
  return json({ reply: parsed.reply, actions });
});
