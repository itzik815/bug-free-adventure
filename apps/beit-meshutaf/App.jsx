/*
 * בית משותף — דשבורד יומי זוגי לסידורים, קניות ומטלות.
 * קובץ React אחד. רץ בדפדפן עם React 18 (UMD) ו-Babel, ושומר הכול ב-localStorage.
 * כדי להעביר לפרויקט Vite/Next: להחליף את השורה הראשונה ב-import מ-'react' ולהסיר את ה-render בסוף.
 */
const { useState, useEffect, useMemo, useRef, useCallback } = React;

/* ---------- תאריכים ---------- */
const pad = (n) => String(n).padStart(2, '0');
const dayKey = (d = new Date()) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const addDays = (key, n) => {
  const [y, m, d] = key.split('-').map(Number);
  return dayKey(new Date(y, m - 1, d + n));
};
const DAYS = ['ראשון', 'שני', 'שלישי', 'רביעי', 'חמישי', 'שישי', 'שבת'];
const MONTHS = ['ינואר', 'פברואר', 'מרץ', 'אפריל', 'מאי', 'יוני', 'יולי', 'אוגוסט', 'ספטמבר', 'אוקטובר', 'נובמבר', 'דצמבר'];
const prettyToday = () => {
  const d = new Date();
  return `יום ${DAYS[d.getDay()]}, ${d.getDate()} ב${MONTHS[d.getMonth()]}`;
};

/* ---------- קבועים ---------- */
const STORE_KEY = 'beit-meshutaf-v1';
const CATS = {
  errands: { label: 'סידורים', color: '#3B7DD8' },
  home: { label: 'בית', color: '#C9822B' },
  bills: { label: 'חשבונות', color: '#5C6B73' },
};
const SHOP_CATS = [
  { key: 'produce', label: 'ירקות ופירות' },
  { key: 'dairy', label: 'מוצרי חלב' },
  { key: 'dry', label: 'יבש' },
  { key: 'home', label: 'לבית' },
];
const PRIZES = ['בוחר/ת איזה סרט רואים', 'בוחר/ת לאן יוצאים', 'פטור/ה מהכלים מחר', 'בוחר/ת מה מזמינים לארוחת ערב'];
const THANKS_BONUS = 2;

let idSeq = Date.now();
const uid = () => (idSeq++).toString(36);

/* ---------- נתוני דוגמה ---------- */
function seed() {
  const today = dayKey();
  const y = (n) => addDays(today, -n);
  const t = (title, owner, cat, points, extra = {}) => ({
    id: uid(), title, owner, cat, points, date: today, done: false, thanked: false, postponed: 0, ...extra,
  });
  const tasks = [
    t('לקנות מתנה ליום ההולדת של סבתא', 'a', 'errands', 20, { done: true }),
    t('לשלם חשבון חשמל', 'b', 'bills', 10, { done: true, thanked: true }),
    t('כביסה לבנה', 'b', 'home', 10, { done: true }),
    t('להחליף נורה במרפסת', 'a', 'home', 10, { postponed: 3 }),
    t('להוריד את הזבל', 'b', 'home', 10),
    t('לקבוע תור לרופא שיניים', 'a', 'errands', 10),
    t('לאסוף חבילה מהדואר', 'b', 'errands', 20),
    t('לנקות את המקרר', 'a', 'home', 20, { date: addDays(today, 1) }),
  ];
  // יומן 7 ימים אחרונים, כדי שהסיכום ירגיש חי
  const log = [];
  const past = [
    [1, 'a', 20, 'לעשות קניות לשבת'], [1, 'b', 10, 'להשקות עציצים'], [1, 'b', 10, 'לפרוק מדיח'],
    [2, 'a', 10, 'לשלם ועד בית'], [2, 'b', 20, 'לסדר את הארון'], [3, 'a', 10, 'להחזיר ספר לספרייה'],
    [3, 'a', 20, 'לנקות את האוטו'], [3, 'b', 10, 'כביסה צבעונית'], [4, 'b', 10, 'להוריד את הזבל'],
    [5, 'a', 10, 'לקנות סוללות'], [5, 'b', 20, 'לבשל לשבוע'], [6, 'a', 10, 'להזמין גז'],
  ];
  for (const [d, who, pts, title] of past) log.push({ type: 'done', who, points: pts, date: y(d), title });
  for (const [d, who] of [[1, 'a'], [2, 'b'], [3, 'a'], [5, 'b']]) log.push({ type: 'thanks', who, points: THANKS_BONUS, date: y(d) });
  for (const task of tasks) if (task.done) log.push({ type: 'done', who: task.owner, points: task.points, date: today, title: task.title, taskId: task.id });
  log.push({ type: 'thanks', who: 'b', points: THANKS_BONUS, date: today, taskId: tasks[1].id });
  for (const d of [5, 3, 1]) log.push({ type: 'postpone', who: 'a', date: y(d), title: 'להחליף נורה במרפסת' });

  return {
    names: { a: 'אני', b: 'הצד השני' },
    tasks,
    shopping: [
      ['עגבניות', 'produce'], ['מלפפונים', 'produce'], ['בננות', 'produce', true], ['חלב 3%', 'dairy'],
      ['קוטג׳', 'dairy'], ['גבינה צהובה', 'dairy', true], ['פסטה', 'dry'], ['אורז', 'dry'], ['קפה', 'dry'],
      ['נייר טואלט', 'home'], ['סבון כלים', 'home'],
    ].map(([name, cat, inCart]) => ({ id: uid(), name, cat, inCart: !!inCart })),
    note: { text: 'לא לשכוח קפה בדרך הביתה ☕', by: 'b', at: Date.now() },
    streak: { count: 4, last: y(1), prev: null },
    log,
    recurring: [
      { id: uid(), title: 'ארנונה', when: 'כל חודשיים, ב-1 לחודש', owner: 'b', cat: 'bills', points: 10 },
      { id: uid(), title: 'ועד בית', when: 'כל חודש', owner: 'a', cat: 'bills', points: 10 },
      { id: uid(), title: 'להוציא את הזבל', when: 'כל ערב', owner: 'b', cat: 'home', points: 10 },
      { id: uid(), title: 'כביסה', when: 'פעמיים בשבוע', owner: 'a', cat: 'home', points: 10 },
    ],
  };
}

/* ---------- אחסון ---------- */
function load() {
  try {
    const raw = localStorage.getItem(STORE_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}
function save(data) {
  try {
    localStorage.setItem(STORE_KEY, JSON.stringify(data));
  } catch {
    /* אחסון לא זמין: האפליקציה ממשיכה לעבוד עד הרענון */
  }
}

/* ---------- לוגיקה ---------- */
const todaysTasks = (tasks) => tasks.filter((t) => t.date === dayKey());

/** הסטריק נספר רק אם היום האחרון שנסגר הוא היום או אתמול. */
function liveStreak(streak) {
  const today = dayKey();
  if (streak.last === today || streak.last === addDays(today, -1)) return streak.count;
  return 0;
}

/** מעדכן את הסטריק אחרי כל שינוי במשימות של היום. */
function updateStreak(data) {
  const today = dayKey();
  const list = todaysTasks(data.tasks);
  const allDone = list.length > 0 && list.every((t) => t.done);
  const s = data.streak;
  if (allDone && s.last !== today) {
    const count = s.last === addDays(today, -1) ? s.count + 1 : 1;
    return { ...data, streak: { count, last: today, prev: { count: s.count, last: s.last } } };
  }
  if (!allDone && s.last === today && s.prev) {
    // משימה נפתחה מחדש: מחזירים את הסטריק למצב שלפני הסגירה
    return { ...data, streak: { ...s.prev, prev: null } };
  }
  return data;
}

/** נתוני 7 הימים האחרונים (כולל היום). */
function weekStats(data) {
  const from = addDays(dayKey(), -6);
  const log = data.log.filter((e) => e.date >= from);
  const points = { a: 0, b: 0 };
  let done = 0;
  let thanks = 0;
  for (const e of log) {
    if (e.type === 'done') {
      done++;
      points[e.who] += e.points;
    }
    if (e.type === 'thanks') {
      thanks++;
      points[e.who] += e.points;
    }
  }
  const worst = [...data.tasks].sort((x, y) => y.postponed - x.postponed)[0];
  return { done, thanks, points, worst: worst && worst.postponed > 0 ? worst : null };
}

function postponeJoke(task) {
  const n = task.postponed;
  if (n >= 5) return `נדחתה ${n} פעמים. בשלב הזה היא כבר בת בית.`;
  if (n >= 3) return `נדחתה ${n} פעמים. עוד דחייה אחת והיא מקבלת מפתח לדירה.`;
  if (n === 2) return 'נדחתה פעמיים. היא מתחילה להתרגל למחר.';
  return 'נדחתה פעם אחת. עוד אפשר להציל את המצב.';
}

/* ---------- אייקונים ---------- */
const Icon = ({ d, size = 22 }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {d}
  </svg>
);
const I = {
  today: <><rect x="3" y="4" width="18" height="17" rx="3" /><path d="M3 9h18M8 2v4M16 2v4M8 14l2.5 2.5L16 12" /></>,
  cart: <><circle cx="9" cy="20" r="1.5" /><circle cx="18" cy="20" r="1.5" /><path d="M2 3h3l2.6 12.4a2 2 0 0 0 2 1.6h7.9a2 2 0 0 0 2-1.6L21 7H6" /></>,
  wheel: <><circle cx="12" cy="12" r="9" /><path d="M12 3v18M3 12h18" /><circle cx="12" cy="12" r="2" /></>,
  wrap: <><path d="M4 20V10M10 20V4M16 20v-7M22 20H2" /></>,
  plus: <path d="M12 5v14M5 12h14" />,
  edit: <><path d="M4 20h4L19 9l-4-4L4 16z" /><path d="M14 6l4 4" /></>,
  // ב-RTL "מחר" הוא קדימה, כלומר שמאלה
  tomorrow: <path d="M15 6l-6 6 6 6" />,
  trash: <><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13" /></>,
  close: <path d="M6 6l12 12M18 6L6 18" />,
};

/* ---------- רכיבים קטנים ---------- */
function OwnerTag({ who, names }) {
  return <span className={`tag owner-${who}`}>{names[who]}</span>;
}

function Toast({ toast, onUndo }) {
  if (!toast) return null;
  return (
    <div className="toast" role="status">
      <span>{toast.text}</span>
      {toast.undo && <button onClick={onUndo}>ביטול</button>}
    </div>
  );
}

/* ---------- סרגל עליון ---------- */
function TopBar({ data, filter, setFilter }) {
  const streak = liveStreak(data.streak);
  return (
    <header className="topbar">
      <div className="topline">
        <div>
          <h1>בית משותף</h1>
          <div className="date">{prettyToday()}</div>
        </div>
        <div className={`streak ${streak ? '' : 'cold'}`} title="ימים ברצף שסגרנו את היום עם 0 משימות פתוחות">
          <span className="flame">{streak >= 7 ? '🏆' : '🔥'}</span>
          <b>{streak}</b>
          <span>{streak === 1 ? 'יום ברצף' : 'ימים ברצף'}</span>
        </div>
      </div>
      <div className="seg" role="tablist" aria-label="סינון לפי אחראי">
        {[
          ['a', data.names.a],
          ['b', data.names.b],
          ['all', 'הכל'],
        ].map(([k, label]) => (
          <button key={k} role="tab" aria-selected={filter === k} className={`seg-${k} ${filter === k ? 'on' : ''}`} onClick={() => setFilter(k)}>
            {label}
          </button>
        ))}
      </div>
    </header>
  );
}

/* ---------- מסך היום ---------- */
function NoteCard({ note, names, active, onSave }) {
  const [editing, setEditing] = useState(false);
  const [text, setText] = useState(note.text);
  useEffect(() => setText(note.text), [note.text]);
  const author = active === 'all' ? (note.by === 'a' ? 'b' : 'a') : active;
  return (
    <section className="note">
      <div className="pin" aria-hidden="true" />
      {editing ? (
        <form
          onSubmit={(e) => {
            e.preventDefault();
            onSave(text.trim() || note.text, author);
            setEditing(false);
          }}
        >
          <label htmlFor="note-text" className="sr">הפתק של היום</label>
          <input id="note-text" value={text} maxLength={80} autoFocus onChange={(e) => setText(e.target.value)} />
          <div className="note-actions">
            <button type="submit" className="btn small">שמירה</button>
            <button type="button" className="btn small ghost" onClick={() => setEditing(false)}>ביטול</button>
          </div>
        </form>
      ) : (
        <>
          <p className="note-text">{note.text}</p>
          <div className="note-foot">
            <span>מאת {names[note.by]}</span>
            <button className="icon-btn" onClick={() => setEditing(true)} aria-label="עריכת הפתק">
              <Icon d={I.edit} size={18} />
            </button>
          </div>
        </>
      )}
    </section>
  );
}

function ProgressCard({ data }) {
  const list = todaysTasks(data.tasks);
  const done = list.filter((t) => t.done).length;
  const pct = list.length ? Math.round((done / list.length) * 100) : 0;
  const { points } = weekStats(data);
  const max = Math.max(points.a, points.b, 1);
  return (
    <section className="card progress">
      <div className="row between">
        <h2>{list.length === 0 ? 'אין משימות להיום' : done === list.length ? 'היום סגור! 🎉' : `${done} מתוך ${list.length} סגורות`}</h2>
        <b className="pct">{pct}%</b>
      </div>
      <div className="bar"><i style={{ width: `${pct}%` }} /></div>
      <div className="points">
        <div className="points-title">נקודות זכות · 7 ימים</div>
        {['a', 'b'].map((w) => (
          <div key={w} className="prow">
            <span className="pname">{data.names[w]}</span>
            <div className="pbar"><i className={`fill-${w}`} style={{ width: `${(points[w] / max) * 100}%` }} /></div>
            <b>{points[w]}</b>
          </div>
        ))}
      </div>
    </section>
  );
}

function TaskRow({ task, names, active, onToggle, onThanks, onPostpone, onDelete }) {
  const [burst, setBurst] = useState(false);
  const canThank = task.done && !task.thanked && (active === 'all' || active !== task.owner);
  return (
    <li className={`task ${task.done ? 'done' : ''}`}>
      <label className="check">
        <input type="checkbox" checked={task.done} onChange={() => onToggle(task.id)} />
        <span className={`box owner-border-${task.owner}`} aria-hidden="true" />
        <span className="sr">{task.title}</span>
      </label>
      <div className="task-body">
        <div className="task-title">{task.title}</div>
        <div className="task-meta">
          <OwnerTag who={task.owner} names={names} />
          <span className="tag cat" style={{ '--c': CATS[task.cat].color }}>{CATS[task.cat].label}</span>
          <span className="pts">+{task.points}</span>
          {task.postponed > 0 && <span className="postponed">נדחתה {task.postponed}×</span>}
        </div>
      </div>
      <div className="task-actions">
        {task.done ? (
          task.thanked ? (
            <span className="thanked" aria-label="קיבל/ה תודה">❤️</span>
          ) : canThank ? (
            <button
              className="thanks"
              onClick={() => {
                setBurst(true);
                setTimeout(() => setBurst(false), 900);
                onThanks(task.id);
              }}
            >
              תודה! ❤️
            </button>
          ) : null
        ) : (
          <>
            <button className="icon-btn" onClick={() => onPostpone(task.id)} aria-label="להעביר למחר" title="למחר">
              <span className="tmr">מחר</span><Icon d={I.tomorrow} size={16} />
            </button>
            <button className="icon-btn faint" onClick={() => onDelete(task.id)} aria-label="מחיקת משימה">
              <Icon d={I.trash} size={16} />
            </button>
          </>
        )}
        {burst && (
          <span className="burst" aria-hidden="true">
            {[0, 1, 2, 3, 4].map((i) => <i key={i} style={{ '--i': i }}>❤</i>)}
          </span>
        )}
      </div>
    </li>
  );
}

function AddTask({ names, defaultOwner, onAdd }) {
  const [open, setOpen] = useState(false);
  const [title, setTitle] = useState('');
  const [owner, setOwner] = useState(defaultOwner);
  const [cat, setCat] = useState('home');
  const [points, setPoints] = useState(10);
  useEffect(() => setOwner(defaultOwner), [defaultOwner]);
  if (!open) {
    return (
      <button className="btn add" onClick={() => setOpen(true)}>
        <Icon d={I.plus} size={20} /> משימה חדשה
      </button>
    );
  }
  return (
    <form
      className="card add-form"
      onSubmit={(e) => {
        e.preventDefault();
        if (!title.trim()) return;
        onAdd({ title: title.trim(), owner, cat, points });
        setTitle('');
        setOpen(false);
      }}
    >
      <label htmlFor="new-task" className="sr">שם המשימה</label>
      <input id="new-task" placeholder="מה צריך לעשות?" value={title} autoFocus onChange={(e) => setTitle(e.target.value)} />
      <div className="chips">
        {['a', 'b'].map((w) => (
          <button type="button" key={w} className={`chip ${owner === w ? `on owner-${w}` : ''}`} onClick={() => setOwner(w)}>{names[w]}</button>
        ))}
      </div>
      <div className="chips">
        {Object.entries(CATS).map(([k, c]) => (
          <button type="button" key={k} className={`chip ${cat === k ? 'on dark' : ''}`} onClick={() => setCat(k)}>{c.label}</button>
        ))}
      </div>
      <div className="chips">
        {[10, 20, 30].map((p) => (
          <button type="button" key={p} className={`chip ${points === p ? 'on dark' : ''}`} onClick={() => setPoints(p)}>+{p}</button>
        ))}
      </div>
      <div className="row gap">
        <button type="submit" className="btn">הוספה להיום</button>
        <button type="button" className="btn ghost" onClick={() => setOpen(false)}>ביטול</button>
      </div>
    </form>
  );
}

function TodayScreen({ data, filter, actions }) {
  const list = todaysTasks(data.tasks).filter((t) => filter === 'all' || t.owner === filter);
  const open = list.filter((t) => !t.done);
  const closed = list.filter((t) => t.done);
  const row = (t) => (
    <TaskRow key={t.id} task={t} names={data.names} active={filter} onToggle={actions.toggle} onThanks={actions.thanks} onPostpone={actions.postpone} onDelete={actions.remove} />
  );
  return (
    <>
      <NoteCard note={data.note} names={data.names} active={filter} onSave={actions.saveNote} />
      <ProgressCard data={data} />
      <section className="card">
        <h2 className="list-title">פתוח להיום {open.length > 0 && <span className="count">{open.length}</span>}</h2>
        {open.length === 0 ? <p className="empty">אין כאן משימות פתוחות. יפה!</p> : <ul className="tasks">{open.map(row)}</ul>}
        {closed.length > 0 && (
          <>
            <h3 className="sub">סגרנו</h3>
            <ul className="tasks">{closed.map(row)}</ul>
          </>
        )}
      </section>
      <AddTask names={data.names} defaultOwner={filter === 'all' ? 'a' : filter} onAdd={actions.add} />
    </>
  );
}

/* ---------- מסך קניות ---------- */
function ShoppingScreen({ data, actions }) {
  const [name, setName] = useState('');
  const [cat, setCat] = useState('produce');
  const inCart = data.shopping.filter((i) => i.inCart).length;
  return (
    <>
      <form
        className="card shop-add"
        onSubmit={(e) => {
          e.preventDefault();
          if (!name.trim()) return;
          actions.addItem(name.trim(), cat);
          setName('');
        }}
      >
        <div className="row gap">
          <label htmlFor="shop-name" className="sr">מוצר</label>
          <input id="shop-name" placeholder="מה חסר?" value={name} onChange={(e) => setName(e.target.value)} />
          <button type="submit" className="btn square" aria-label="הוספה"><Icon d={I.plus} /></button>
        </div>
        <div className="chips">
          {SHOP_CATS.map((c) => (
            <button type="button" key={c.key} className={`chip ${cat === c.key ? 'on dark' : ''}`} onClick={() => setCat(c.key)}>{c.label}</button>
          ))}
        </div>
      </form>

      {SHOP_CATS.map((c) => {
        const items = data.shopping.filter((i) => i.cat === c.key);
        if (!items.length) return null;
        return (
          <section key={c.key} className="card">
            <h2 className="list-title">{c.label} <span className="count">{items.filter((i) => !i.inCart).length}</span></h2>
            <ul className="shop">
              {items.map((i) => (
                <li key={i.id} className={i.inCart ? 'in' : ''}>
                  <label className="check">
                    <input type="checkbox" checked={i.inCart} onChange={() => actions.toggleItem(i.id)} />
                    <span className="box" aria-hidden="true" />
                    <span className="item-name">{i.name}</span>
                  </label>
                </li>
              ))}
            </ul>
          </section>
        );
      })}

      {data.shopping.length === 0 && <p className="empty card">הרשימה ריקה. מוסיפים מלמעלה.</p>}

      <button className="btn ghost wide" disabled={!inCart} onClick={actions.clearCart}>
        <Icon d={I.trash} size={18} /> לנקות {inCart ? `${inCart} פריטים שסומנו` : 'פריטים שסומנו'}
      </button>
    </>
  );
}

/* ---------- מסך הגרלה ---------- */
function fairCoin() {
  try {
    const a = new Uint32Array(1);
    crypto.getRandomValues(a);
    return a[0] % 2 === 0 ? 'a' : 'b';
  } catch {
    return Math.random() < 0.5 ? 'a' : 'b';
  }
}

function RaffleScreen({ data, actions }) {
  const openTasks = todaysTasks(data.tasks).filter((t) => !t.done);
  const [text, setText] = useState('');
  const [pickId, setPickId] = useState('');
  const [angle, setAngle] = useState(0);
  const [spinning, setSpinning] = useState(false);
  const [winner, setWinner] = useState(null);
  const [placed, setPlaced] = useState(false);
  const reduce = useRef(typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches);

  const picked = openTasks.find((t) => t.id === pickId);
  const subject = picked ? picked.title : text.trim();

  function spin() {
    if (!subject || spinning) return;
    const w = fairCoin();
    // הגלגל: חצי שמאלי (180°–360°) = a, חצי ימני (0°–180°) = b. המחוג למעלה.
    // אחרי סיבוב של θ, מתחת למחוג נמצאת הזווית 360−θ. לכן a ← θ≡90, b ← θ≡270.
    const target = w === 'a' ? 90 : 270;
    const jitter = Math.floor(Math.random() * 120) - 60;
    const base = angle - (angle % 360);
    const next = base + 360 * 6 + target + jitter;
    setWinner(null);
    setPlaced(false);
    setSpinning(true);
    setAngle(next);
    setTimeout(() => {
      setSpinning(false);
      setWinner(w);
    }, reduce.current ? 50 : 3600);
  }

  return (
    <>
      <section className="card">
        <h2>מי עושה?</h2>
        <p className="muted">משימה שאף אחד לא רוצה? הגלגל מחליט, חמישים-חמישים.</p>
        <label htmlFor="raffle-text" className="sr">המשימה להגרלה</label>
        <input
          id="raffle-text"
          placeholder="למשל: לנקות את התנור"
          value={text}
          onChange={(e) => {
            setText(e.target.value);
            setPickId('');
          }}
        />
        {openTasks.length > 0 && (
          <>
            <div className="or">או לבחור ממשימה פתוחה</div>
            <div className="chips wrap">
              {openTasks.map((t) => (
                <button
                  type="button"
                  key={t.id}
                  className={`chip ${pickId === t.id ? 'on dark' : ''}`}
                  onClick={() => {
                    setPickId(pickId === t.id ? '' : t.id);
                    setText('');
                  }}
                >
                  {t.title}
                </button>
              ))}
            </div>
          </>
        )}
      </section>

      <section className="wheel-wrap">
        <div className="pointer" aria-hidden="true" />
        <div className="wheel" style={{ transform: `rotate(${angle}deg)`, transition: spinning && !reduce.current ? 'transform 3.5s cubic-bezier(.17,.67,.21,1)' : 'none' }}>
          <span className="w-a">{data.names.a}</span>
          <span className="w-b">{data.names.b}</span>
        </div>
      </section>

      <button className="btn wide big" onClick={spin} disabled={!subject || spinning}>
        {spinning ? 'מסתובב…' : 'סובב רולטה'}
      </button>

      {winner && (
        <section className={`card result owner-bg-${winner}`} role="status">
          <div className="result-who">{data.names[winner]}</div>
          <div>לוקח/ת את "{subject}" הפעם</div>
          {placed ? (
            <div className="placed">שובץ להיום ✓</div>
          ) : (
            <button
              className="btn light"
              onClick={() => {
                actions.assign(subject, winner, picked?.id);
                setPlaced(true);
              }}
            >
              שבץ בהיום
            </button>
          )}
        </section>
      )}
    </>
  );
}

/* ---------- מסך סיכום ---------- */
function WrapScreen({ data, actions }) {
  const s = weekStats(data);
  const leader = s.points.a === s.points.b ? null : s.points.a > s.points.b ? 'a' : 'b';
  const prize = PRIZES[new Date().getDate() % PRIZES.length];
  return (
    <>
      <section className="wrap">
        <div className="wrap-kicker">הסיכום שלנו · 7 ימים</div>
        <div className="wrap-big">{s.done}</div>
        <div className="wrap-label">משימות סגרנו ביחד</div>

        <div className="wrap-card owner-bg-wrap">
          <div className="wrap-sub">מצטיין/ת השבוע</div>
          {leader ? (
            <>
              <div className="wrap-name">{data.names[leader]}</div>
              <div>{s.points[leader]} נקודות, מול {s.points[leader === 'a' ? 'b' : 'a']}</div>
              <div className="prize">הפרס: {prize}</div>
            </>
          ) : (
            <>
              <div className="wrap-name">תיקו!</div>
              <div>{s.points.a} נקודות כל אחד. הפרס מתחלק.</div>
            </>
          )}
        </div>

        <div className="wrap-grid">
          <div className="wrap-tile">
            <div className="wrap-num">{s.thanks}</div>
            <div>פרגונים ותודות</div>
          </div>
          <div className="wrap-tile">
            <div className="wrap-num">{liveStreak(data.streak)}</div>
            <div>ימים ברצף</div>
          </div>
        </div>

        {s.worst && (
          <div className="wrap-card worst">
            <div className="wrap-sub">המשימה הכי נדחית</div>
            <div className="wrap-name small">"{s.worst.title}"</div>
            <div>{postponeJoke(s.worst)}</div>
          </div>
        )}
      </section>

      <section className="card">
        <h2 className="list-title">מטלות קבועות</h2>
        <ul className="recurring">
          {data.recurring.map((r) => (
            <li key={r.id}>
              <div>
                <div className="task-title">{r.title}</div>
                <div className="task-meta">
                  <OwnerTag who={r.owner} names={data.names} />
                  <span className="muted small">{r.when}</span>
                </div>
              </div>
              <button className="btn small ghost" onClick={() => actions.add({ title: r.title, owner: r.owner, cat: r.cat, points: r.points })}>
                להיום
              </button>
            </li>
          ))}
        </ul>
      </section>

      <section className="card">
        <h2 className="list-title">השמות שלנו</h2>
        <div className="row gap">
          {['a', 'b'].map((w) => (
            <div key={w} className="name-field">
              <label htmlFor={`name-${w}`} className={`dotlabel owner-text-${w}`}>{w === 'a' ? 'צבע כתום' : 'צבע ירוק'}</label>
              <input id={`name-${w}`} value={data.names[w]} maxLength={14} onChange={(e) => actions.rename(w, e.target.value)} />
            </div>
          ))}
        </div>
      </section>

      <button className="btn ghost wide faint-btn" onClick={actions.reset}>איפוס לנתוני הדוגמה</button>
    </>
  );
}

/* ---------- האפליקציה ---------- */
const TABS = [
  { key: 'today', label: 'היום', icon: I.today },
  { key: 'shop', label: 'קניות', icon: I.cart },
  { key: 'raffle', label: 'הגרלה', icon: I.wheel },
  { key: 'wrap', label: 'סיכום', icon: I.wrap },
];

function App() {
  const hot = window.claude?.hot;
  const [data, setData] = useState(() => load() || seed());
  const [filter, setFilter] = useState('all');
  const [tab, setTab] = useState('today');
  const [toast, setToast] = useState(null);
  const undoRef = useRef(null);
  const toastTimer = useRef(null);

  // שמירה אוטומטית
  useEffect(() => save(data), [data]);
  // שומר טאב וסינון כשהדף מתעדכן לגרסה חדשה
  useEffect(() => {
    hot?.ready?.((d) => {
      if (d?.tab) setTab(d.tab);
      if (d?.filter) setFilter(d.filter);
    });
  }, []);
  useEffect(() => {
    hot?.snapshot?.(() => ({ filter, tab }));
  }, [filter, tab]);

  const showToast = useCallback((text, undoData) => {
    undoRef.current = undoData || null;
    setToast({ text, undo: !!undoData });
    clearTimeout(toastTimer.current);
    toastTimer.current = setTimeout(() => setToast(null), 4000);
  }, []);

  const update = (fn) => setData((d) => updateStreak(fn(d)));

  const actions = {
    toggle(id) {
      update((d) => {
        const task = d.tasks.find((t) => t.id === id);
        const done = !task.done;
        const tasks = d.tasks.map((t) => (t.id === id ? { ...t, done, thanked: done ? t.thanked : false } : t));
        const log = done
          ? [...d.log, { type: 'done', who: task.owner, points: task.points, date: dayKey(), title: task.title, taskId: id }]
          : d.log.filter((e) => e.taskId !== id);
        return { ...d, tasks, log };
      });
    },
    thanks(id) {
      update((d) => {
        const task = d.tasks.find((t) => t.id === id);
        return {
          ...d,
          tasks: d.tasks.map((t) => (t.id === id ? { ...t, thanked: true } : t)),
          log: [...d.log, { type: 'thanks', who: task.owner, points: THANKS_BONUS, date: dayKey(), taskId: id }],
        };
      });
    },
    postpone(id) {
      update((d) => {
        const task = d.tasks.find((t) => t.id === id);
        return {
          ...d,
          tasks: d.tasks.map((t) => (t.id === id ? { ...t, date: addDays(dayKey(), 1), postponed: t.postponed + 1 } : t)),
          log: [...d.log, { type: 'postpone', who: task.owner, date: dayKey(), title: task.title }],
        };
      });
      showToast('הועבר למחר', data);
    },
    remove(id) {
      const before = data;
      update((d) => ({ ...d, tasks: d.tasks.filter((t) => t.id !== id) }));
      showToast('המשימה נמחקה', before);
    },
    add({ title, owner, cat, points }) {
      update((d) => ({
        ...d,
        tasks: [...d.tasks, { id: uid(), title, owner, cat, points, date: dayKey(), done: false, thanked: false, postponed: 0 }],
      }));
      showToast(`"${title}" נוסף להיום`);
    },
    saveNote(text, by) {
      update((d) => ({ ...d, note: { text, by, at: Date.now() } }));
    },
    addItem(name, cat) {
      update((d) => ({ ...d, shopping: [...d.shopping, { id: uid(), name, cat, inCart: false }] }));
    },
    toggleItem(id) {
      update((d) => ({ ...d, shopping: d.shopping.map((i) => (i.id === id ? { ...i, inCart: !i.inCart } : i)) }));
    },
    clearCart() {
      const before = data;
      update((d) => ({ ...d, shopping: d.shopping.filter((i) => !i.inCart) }));
      showToast('הפריטים שסומנו נוקו', before);
    },
    assign(title, owner, existingId) {
      update((d) => {
        if (existingId) {
          return { ...d, tasks: d.tasks.map((t) => (t.id === existingId ? { ...t, owner } : t)) };
        }
        return {
          ...d,
          tasks: [...d.tasks, { id: uid(), title, owner, cat: 'home', points: 20, date: dayKey(), done: false, thanked: false, postponed: 0 }],
        };
      });
    },
    rename(w, name) {
      setData((d) => ({ ...d, names: { ...d.names, [w]: name || (w === 'a' ? 'אני' : 'הצד השני') } }));
    },
    reset() {
      const before = data;
      setData(seed());
      showToast('חזרנו לנתוני הדוגמה', before);
    },
  };

  return (
    <div className="app">
      <TopBar data={data} filter={filter} setFilter={setFilter} />
      <main>
        {tab === 'today' && <TodayScreen data={data} filter={filter} actions={actions} />}
        {tab === 'shop' && <ShoppingScreen data={data} actions={actions} />}
        {tab === 'raffle' && <RaffleScreen data={data} actions={actions} />}
        {tab === 'wrap' && <WrapScreen data={data} actions={actions} />}
      </main>
      <Toast
        toast={toast}
        onUndo={() => {
          if (undoRef.current) setData(undoRef.current);
          undoRef.current = null;
          setToast(null);
        }}
      />
      <nav className="tabs" aria-label="ניווט">
        {TABS.map((t) => (
          <button key={t.key} className={tab === t.key ? 'on' : ''} aria-current={tab === t.key ? 'page' : undefined} onClick={() => setTab(t.key)}>
            <Icon d={t.icon} />
            <span>{t.label}</span>
          </button>
        ))}
      </nav>
    </div>
  );
}

/* ---------- עיצוב ---------- */
const CSS = `
:root{color-scheme:light dark;
  --bg:light-dark(#FBF7F2,#141719);--card:light-dark(#FFFFFF,#1E2326);--ink:light-dark(#1E2326,#F1F2EE);
  --soft:light-dark(#5F676B,#A8B0B3);--line:light-dark(#ECE6DE,#2C3337);
  --a:#EE5A36;--a-soft:light-dark(#FFE6DE,#4A2419);--a-ink:light-dark(#C8401F,#FF9B80);
  --b:#12897C;--b-soft:light-dark(#D6F2EE,#12352F);--b-ink:light-dark(#0D6F64,#6FDCCB);
  --note:light-dark(#FFE68A,#4D4212);--note-ink:light-dark(#3D3410,#FFF2BF);
  --shadow:0 1px 2px rgba(30,35,38,.06),0 6px 18px rgba(30,35,38,.07)}
:root[data-theme=light]{color-scheme:light}:root[data-theme=dark]{color-scheme:dark}
*{box-sizing:border-box;min-width:0}
html,body{margin:0;height:100%}
body{background:var(--bg);color:var(--ink);font:16px/1.5 Heebo,Assistant,system-ui,sans-serif;overflow-x:clip}
button,input{font:inherit;color:inherit}
button{cursor:pointer}
:focus-visible{outline:3px solid var(--b);outline-offset:2px;border-radius:8px}
.sr{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0);white-space:nowrap}
h1,h2,h3{margin:0;line-height:1.15}
h2{font-size:18px;font-weight:700}
p{margin:0}
.app{max-width:430px;margin-inline:auto;min-height:100%;padding-bottom:calc(84px + env(safe-area-inset-bottom,0px))}
main{display:grid;gap:12px;padding:12px 14px}

.topbar{position:sticky;top:0;z-index:5;background:var(--bg);padding:14px 14px 10px;border-block-end:1px solid var(--line)}
.topline{display:flex;align-items:center;justify-content:space-between;gap:12px}
.topbar h1{font-size:24px;font-weight:800}
.date{color:var(--soft);font-size:14px}
.streak{display:flex;align-items:center;gap:6px;background:var(--a-soft);color:var(--ink);border-radius:999px;padding:6px 12px;font-size:14px;white-space:nowrap}
.streak b{font-size:18px}
.streak.cold{filter:grayscale(1);opacity:.7}
.seg{display:grid;grid-template-columns:1fr 1fr 1fr;gap:4px;background:var(--card);border-radius:14px;padding:4px;margin-block-start:10px;box-shadow:var(--shadow)}
.seg button{border:0;background:none;border-radius:10px;min-height:38px;font-weight:500;color:var(--soft)}
.seg button.on{color:#fff;font-weight:700}
.seg .seg-a.on{background:var(--a)}.seg .seg-b.on{background:var(--b)}.seg .seg-all.on{background:var(--ink);color:var(--bg)}

.card{background:var(--card);border-radius:20px;padding:16px;box-shadow:var(--shadow);display:grid;gap:10px}
.row{display:flex;align-items:center}.between{justify-content:space-between}.gap{gap:8px}
.muted{color:var(--soft)}.small{font-size:13px}

.note{position:relative;background:var(--note);color:var(--note-ink);border-radius:6px 6px 22px 6px;padding:18px 16px 12px;transform:rotate(-1deg);box-shadow:0 8px 18px rgba(120,90,0,.15)}
.pin{position:absolute;top:-6px;inset-inline-start:50%;width:14px;height:14px;border-radius:50%;background:var(--a);box-shadow:0 2px 3px rgba(0,0,0,.25)}
.note-text{font-size:19px;font-weight:700;line-height:1.35}
.note-foot{display:flex;align-items:center;justify-content:space-between;font-size:13px;opacity:.85;margin-block-start:6px}
.note input{background:rgba(255,255,255,.5);border-color:transparent}
.note-actions{display:flex;gap:8px;margin-block-start:8px}

.progress .pct{font-size:22px}
.bar{height:12px;border-radius:99px;background:var(--line);overflow:hidden}
.bar i{display:block;height:100%;border-radius:99px;background:linear-gradient(90deg,var(--b),var(--a));transition:width .4s}
.points{display:grid;gap:6px;margin-block-start:4px}
.points-title{font-size:13px;color:var(--soft)}
.prow{display:grid;grid-template-columns:72px 1fr 32px;align-items:center;gap:8px;font-size:14px}
.pname{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.pbar{height:8px;border-radius:99px;background:var(--line);overflow:hidden}
.pbar i{display:block;height:100%;border-radius:99px;transition:width .4s}
.fill-a{background:var(--a)}.fill-b{background:var(--b)}
.prow b{text-align:end}

.list-title{display:flex;align-items:center;gap:8px}
.count{font-size:13px;background:var(--line);border-radius:99px;padding:1px 9px;font-weight:500}
.sub{font-size:14px;color:var(--soft);font-weight:500;margin-block-start:4px}
.empty{color:var(--soft);font-size:15px}
.tasks,.shop,.recurring{list-style:none;margin:0;padding:0;display:grid}
.task{display:flex;align-items:flex-start;gap:10px;padding:10px 0;border-block-end:1px solid var(--line);position:relative}
.task:last-child{border-block-end:0}
.task-body{flex:1;display:grid;gap:4px}
.task-title{font-weight:500;line-height:1.3}
.task.done .task-title{color:var(--soft);text-decoration:line-through}
.task-meta{display:flex;flex-wrap:wrap;gap:6px;align-items:center;font-size:12px}
.tag{border-radius:99px;padding:1px 9px;font-weight:700;font-size:12px}
.owner-a{background:var(--a-soft);color:var(--a-ink)}.owner-b{background:var(--b-soft);color:var(--b-ink)}
.cat{color:var(--c);border:1px solid color-mix(in srgb,var(--c) 40%,transparent)}
.pts{font-weight:700;color:var(--soft)}
.postponed{color:var(--a);font-weight:700}
.task-actions{display:flex;align-items:center;gap:2px;position:relative}
.icon-btn{border:0;background:none;min-width:40px;min-height:40px;border-radius:12px;display:inline-flex;align-items:center;justify-content:center;gap:2px;color:var(--soft)}
.icon-btn:hover{background:var(--line)}
.icon-btn.faint{opacity:.6}
.tmr{font-size:13px;font-weight:500}
.thanks{border:0;border-radius:99px;background:var(--a-soft);color:var(--a-ink);font-weight:700;font-size:14px;padding:8px 12px;min-height:40px}
.thanked{font-size:18px;padding:8px}
.burst{position:absolute;inset:0;pointer-events:none}
.burst i{position:absolute;top:30%;inset-inline-start:40%;font-style:normal;color:var(--a);font-size:16px;animation:pop .9s ease-out forwards;--dx:calc((var(--i) - 2) * 16px)}
@keyframes pop{0%{transform:translate(0,0) scale(.6);opacity:1}100%{transform:translate(var(--dx),-46px) scale(1.2);opacity:0}}

.check{display:flex;align-items:center;gap:10px;cursor:pointer;min-height:40px}
.check input{position:absolute;opacity:0;width:1px;height:1px}
.box{width:26px;height:26px;border-radius:9px;border:2px solid var(--soft);flex:none;display:grid;place-items:center;transition:background .2s}
.owner-border-a{border-color:var(--a)}.owner-border-b{border-color:var(--b)}
.check input:checked + .box{background:var(--ink);border-color:var(--ink)}
.check input:checked + .owner-border-a{background:var(--a);border-color:var(--a)}
.check input:checked + .owner-border-b{background:var(--b);border-color:var(--b)}
.check input:checked + .box::after{content:"";width:10px;height:6px;border:solid #fff;border-width:0 0 2.5px 2.5px;transform:rotate(-45deg) translate(1px,-1px)}
.check input:focus-visible + .box{outline:3px solid var(--b);outline-offset:2px}

input{width:100%;border:1.5px solid var(--line);background:var(--bg);border-radius:14px;padding:12px 14px;font-size:16px;min-height:48px}
input:focus{border-color:var(--b);outline:none}
.btn{border:0;border-radius:14px;background:var(--ink);color:var(--bg);font-weight:700;min-height:48px;padding:0 18px;display:inline-flex;align-items:center;justify-content:center;gap:8px}
.btn:disabled{opacity:.45;cursor:default}
.btn.ghost{background:transparent;color:var(--ink);border:1.5px solid var(--line)}
.btn.small{min-height:36px;padding:0 12px;font-size:14px;border-radius:10px}
.btn.wide{width:100%}.btn.big{min-height:58px;font-size:19px;background:var(--a);color:#fff}
.btn.square{width:48px;padding:0;flex:none}
.btn.add{background:var(--card);color:var(--ink);box-shadow:var(--shadow);width:100%}
.btn.light{background:#fff;color:#1E2326}
.faint-btn{color:var(--soft);font-weight:500}
.chips{display:flex;gap:6px;overflow-x:auto;padding-block:2px}
.chips.wrap{flex-wrap:wrap;overflow:visible}
.chip{border:1.5px solid var(--line);background:var(--card);border-radius:99px;padding:6px 14px;font-size:14px;white-space:nowrap;min-height:38px}
.chip.on.dark{background:var(--ink);color:var(--bg);border-color:var(--ink)}
.chip.on.owner-a{background:var(--a);color:#fff;border-color:var(--a)}.chip.on.owner-b{background:var(--b);color:#fff;border-color:var(--b)}

.shop li{border-block-end:1px solid var(--line)}.shop li:last-child{border:0}
.shop .check{padding:6px 0}
.shop li.in .item-name{text-decoration:line-through;color:var(--soft)}

.or{font-size:13px;color:var(--soft);text-align:center}
.wheel-wrap{position:relative;display:grid;place-items:center;padding-block:14px 4px}
.wheel{width:min(260px,70vw);aspect-ratio:1;border-radius:50%;position:relative;
  background:conic-gradient(var(--b) 0 180deg,var(--a) 180deg 360deg);box-shadow:var(--shadow),inset 0 0 0 8px rgba(255,255,255,.35)}
.wheel::after{content:"";position:absolute;inset:42%;border-radius:50%;background:var(--card);box-shadow:0 2px 6px rgba(0,0,0,.2)}
.wheel span{position:absolute;top:50%;color:#fff;font-weight:800;font-size:18px;transform:translateY(-50%);max-width:34%;text-align:center;line-height:1.1}
/* מיקום פיזי בכוונה: תואם לצבעי הגלגל, לא לכיוון הטקסט */
.w-a{left:10%}.w-b{right:10%}
.pointer{position:absolute;top:2px;width:0;height:0;border-inline:14px solid transparent;border-top:24px solid var(--ink);z-index:2}
.result{text-align:center;color:#fff;justify-items:center}
.owner-bg-a{background:var(--a)}.owner-bg-b{background:var(--b)}
.result-who{font-size:34px;font-weight:800}
.placed{font-weight:700}

.wrap{border-radius:26px;padding:22px 18px;display:grid;gap:12px;color:#fff;background:linear-gradient(160deg,#12897C 0%,#0F5F57 55%,#EE5A36 140%);box-shadow:var(--shadow)}
.wrap-kicker{font-size:14px;opacity:.9}
.wrap-big{font-size:76px;font-weight:800;line-height:.95}
.wrap-label{font-size:20px;font-weight:700;margin-block-start:-4px}
.wrap-card{background:rgba(255,255,255,.14);border-radius:18px;padding:14px;display:grid;gap:4px}
.wrap-card.owner-bg-wrap{background:#FFE68A;color:#3D3410}
.wrap-sub{font-size:13px;opacity:.85}
.wrap-name{font-size:30px;font-weight:800;line-height:1.1}
.wrap-name.small{font-size:20px}
.prize{margin-block-start:4px;font-weight:700}
.wrap-grid{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.wrap-tile{background:rgba(255,255,255,.14);border-radius:18px;padding:14px;font-size:14px}
.wrap-num{font-size:36px;font-weight:800;line-height:1}
.worst{background:rgba(0,0,0,.18)}
.recurring li{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:10px 0;border-block-end:1px solid var(--line)}
.recurring li:last-child{border:0}
.name-field{flex:1;display:grid;gap:4px}
.dotlabel{font-size:13px;font-weight:700}
.owner-text-a{color:var(--a-ink)}.owner-text-b{color:var(--b-ink)}

.toast{position:fixed;bottom:calc(86px + env(safe-area-inset-bottom,0px));inset-inline:0;margin-inline:auto;width:min(400px,calc(100% - 28px));background:var(--ink);color:var(--bg);border-radius:14px;padding:10px 14px;display:flex;justify-content:space-between;align-items:center;gap:10px;z-index:9;box-shadow:var(--shadow)}
.toast button{border:0;background:none;color:var(--bg);font-weight:800;text-decoration:underline;min-height:36px}
.tabs{position:fixed;bottom:0;inset-inline:0;margin-inline:auto;max-width:430px;display:grid;grid-template-columns:repeat(4,1fr);background:var(--card);border-block-start:1px solid var(--line);padding:6px 6px calc(6px + env(safe-area-inset-bottom,0px));z-index:8}
.tabs button{border:0;background:none;display:grid;justify-items:center;gap:2px;padding:6px 0;min-height:54px;color:var(--soft);font-size:13px;border-radius:12px}
.tabs button.on{color:var(--a-ink);font-weight:700}
@media(prefers-reduced-motion:reduce){*{animation:none!important;transition:none!important}}
`;

const style = document.createElement('style');
style.textContent = CSS;
document.head.appendChild(style);

ReactDOM.createRoot(document.getElementById('root')).render(<App />);
