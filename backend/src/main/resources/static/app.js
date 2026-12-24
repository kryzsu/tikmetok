/* The engine of the learning app. Lessons come from the API (/api/course), so new
   lessons need no change here. The lesson file is described in README.md */
{
const $ = id => document.getElementById(id);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const lines = s => Array.isArray(s) ? s.join('\n') : String(s ?? '');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
const TABNAMES = {summary:'Summary', explanation:'Explanation', code:'Code', term:'Term', source:'Source'};

/* ---------- state: the course and the user's progress come from the API ---------- */
let course, user, texts = {}, lessons = {}, errors = {}, progress = {lesson: {}, quiz: {}, right: {}};
const lessonData = id => progress.lesson[id] ??= {};
const toast = $('toast');
let toastTimer;
function say(s) { toast.textContent = s; toast.hidden = false; clearTimeout(toastTimer); toastTimer = setTimeout(() => toast.hidden = true, 5000) }
const sync = p => p.catch(e => say('Your progress was not saved. ' + e.message));
const saveFlags = (id, patch) => sync(Auth.api(`/api/progress/lessons/${encodeURIComponent(id)}`, {method: 'PUT', body: patch}));
let whereTimer;
const saveWhere = id => { clearTimeout(whereTimer); whereTimer = setTimeout(() => sync(Auth.api('/api/progress/where', {method: 'PUT', body: {lesson: id}})), 1500) };

/* ---------- text: **bold**, `code`, - list, empty line = new paragraph ---------- */
function toHtml(s) {
  const b = t => esc(t).replace(/\*\*(.+?)\*\*/g, '<b>$1</b>').replace(/`(.+?)`/g, '<code>$1</code>');
  return lines(s).split(/\n\s*\n/).map(r => {
    const x = r.split('\n');
    return x.every(y => y.startsWith('- ')) ? '<ul>' + x.map(y => '<li>' + b(y.slice(2)) + '</li>').join('') + '</ul>' : '<p>' + x.map(b).join('<br>') + '</p>';
  }).join('');
}

/* ---------- icons, centred on 0,0 ---------- */
const T = 'class="shape"', V = 'class="stroke"';
const ICONS = {
  phone: `<rect ${T} x="-17" y="-29" width="34" height="58" rx="6"/><path ${V} d="M-5 21H5"/>`,
  server: `<rect ${T} x="-28" y="-28" width="56" height="56" rx="6"/><path ${V} d="M-28 0H28M-16 -14H2M-16 14H2M16 -14h.1M16 14h.1"/>`,
  database: `<path ${T} d="M-26 -19V19C-26 31 26 31 26 19V-19"/><ellipse ${T} cx="0" cy="-19" rx="26" ry="9"/><path ${V} d="M-26 0C-26 12 26 12 26 0"/>`,
  queue: `<rect ${T} x="-32" y="-18" width="64" height="36" rx="6"/><path ${V} d="M-12 -18V18M10 -18V18"/>`,
  balancer: `<path ${T} d="M0 -30L30 0L0 30L-30 0Z"/><path ${V} d="M0 -14V0M0 0L-12 10M0 0L12 10"/>`,
  card: `<rect ${T} x="-32" y="-22" width="64" height="44" rx="6"/><path ${V} d="M-32 -8H32M-20 9H-2"/>`,
  warehouse: `<path ${T} d="M-30 28V-8L0 -28L30 -8V28Z"/><path ${V} d="M-14 28V6H14V28M-14 17H14"/>`,
  truck: `<path ${T} d="M-32 16V-18H8V-8H22L32 4V16Z"/><circle ${T} cx="-16" cy="18" r="8"/><circle ${T} cx="18" cy="18" r="8"/><path ${V} d="M8 -8V16"/>`,
  file: `<path ${T} d="M-20 -28H8L22 -14V28H-20Z"/><path ${V} d="M8 -28V-14H22M-10 0H12M-10 12H12"/>`,
  image: `<path ${T} d="M0 -26L30 -12L0 2L-30 -12Z"/><path ${V} d="M-30 0L0 14L30 0M-30 12L0 26L30 12"/>`,
  container: `<rect ${T} x="-32" y="-20" width="64" height="40" rx="3"/><path ${V} d="M-20 -12V12M-8 -12V12M4 -12V12M16 -12V12"/>`,
  laptop: `<rect ${T} x="-24" y="-22" width="48" height="32" rx="3"/><path ${V} d="M-32 18H32"/>`
};

/* ---------- animation: each frame depends only on time, so it can be scrubbed ---------- */
function animation(j, svg, caption, scrub) {
  const W = 360, H = 400, pos = {}, el = {}, conns = {};
  j.nodes.forEach(e => pos[e.id] = [e.x / 100 * W, e.y / 100 * H]);
  svg.setAttribute('viewBox', `0 0 ${W} ${H}`);
  svg.innerHTML = (j.links || []).map(([a, b]) => `<line class="conns" data-v="${esc(a + '-' + b)}" x1="${pos[a][0]}" y1="${pos[a][1]}" x2="${pos[b][0]}" y2="${pos[b][1]}"/>`).join('')
    + j.nodes.map(e => `<g class="el" data-e="${esc(e.id)}" transform="translate(${pos[e.id]})"><g class="drawing">${ICONS[e.icon] || ICONS.server}</g><path class="x" d="M-18 -18L18 18M18 -18L-18 18"/><text y="50">${esc(e.name)}</text><text class="value" y="70"></text></g>`).join('') + '<g class="messageLayer"></g>';
  svg.querySelectorAll('[data-e]').forEach(x => el[x.dataset.e] = x);
  svg.querySelectorAll('[data-v]').forEach(x => conns[x.dataset.v] = x);
  const layer = svg.querySelector('.messageLayer');
  let total = 0; const starts = j.steps.map(s => { const k = total; total += s.seconds; return k });
  let key = '', msgs = [];
  const m = {t: 0, total, end: false, draw(t) {
    m.t = t = Math.max(0, Math.min(total, t)); m.end = t >= total;
    let i = starts.length - 1; while (i && starts[i] > t) i--;
    const s = j.steps[i], p = Math.min(1, (t - starts[i]) / s.seconds), applied = !s.messages || p >= .66;
    if (key !== i + ':' + applied) {
      const fresh = !key.startsWith(i + ':'); key = i + ':' + applied;
      const a = {}, r = {}, v = {};
      j.nodes.forEach(e => { a[e.id] = e.state || 'ok'; r[e.id] = e.value });
      j.steps.slice(0, applied ? i + 1 : i).forEach(x => { Object.assign(a, x.state); Object.assign(r, x.value); Object.assign(v, x.linkState) });
      for (const id in el) { el[id].setAttribute('class', 'el ' + a[id]); el[id].querySelector('.value').textContent = r[id] ?? '' }
      for (const id in conns) { const [q, w] = (j.links.find(x => x.join('-') === id)); conns[id].setAttribute('class', 'conns ' + (a[q] === 'hidden' || a[w] === 'hidden' ? 'hidden' : v[id] || '')) }
      if (fresh) {
        caption.textContent = s.caption || '';
        layer.innerHTML = (s.messages || []).map(u => { const w = String(u.text || '').length * 7.8 + 22; return `<g class="msgs"><rect x="${-w / 2}" y="-14" width="${w}" height="28" rx="14"/><text y="5">${esc(u.text)}</text></g>` }).join('');
        msgs = [...layer.children];
      }
    }
    msgs.forEach((g, n) => {
      const u = s.messages[n], [x1, y1] = pos[u.from], [x2, y2] = pos[u.to];
      let q = Math.min(1, p / .64); q = q * q * (3 - 2 * q);
      if (reducedMotion.matches) q = .5;
      const el = u.lost && q >= .5; if (el) q = .5;
      const f = .16 + q * .68, w = String(u.text || '').length * 3.9 + 13;
      const x = Math.max(w, Math.min(W - w, x1 + (x2 - x1) * f));
      g.setAttribute('transform', `translate(${x} ${y1 + (y2 - y1) * f})`);
      g.setAttribute('class', el ? 'msgs isLost' : 'msgs');
      g.style.opacity = !u.lost && p > .68 && !reducedMotion.matches ? Math.max(0, 1 - (p - .68) * 12) : 1;
    });
    scrub.value = t / total * 1000;
  }};
  m.draw(0);
  return m;
}

/* ---------- cards ---------- */
const feed = $('feed');
let active = null, lastTime = 0;
const elem = (cls, html) => { const s = document.createElement('section'); s.className = 'k ' + cls; s.innerHTML = html; return s };

function lessonCard(id, repeat) {
  const l = lessons[id];
  if (!l) return Object.assign(elem('bad', `<div class="tag">Lesson needs fixing</div><h1>${esc(id)}</h1><pre>${esc(errors[id].join('\n'))}</pre>`), {lesson: id});
  const sz = l.cards || [], name = x => x.title || TABNAMES[x.type] || 'Text';
  const k = elem('', `${repeat ? '<div class="tag">Review</div>' : ''}<h1>${esc(l.title)}</h1>
   <div class="tabs" role="tablist">${['Video', ...sz.map(name)].map((n, i) => `<button role="tab" aria-selected="${!i}">${esc(n)}</button>`).join('')}</div>
   <div class="hs"><div class="film">${l.video ? `<video src="${esc(l.video)}" playsinline muted controls preload="metadata">${l.captionsFile ? `<track default kind="captions" srclang="en" src="${esc(l.captionsFile)}">` : ''}</video>`
     : `<svg role="img" aria-label="${esc('Animation: ' + l.title)}"></svg><p class="caption"></p><div class="scrub"><button class="play" aria-label="Play">▶</button><input type="range" min="0" max="1000" value="0" aria-label="Seek"></div>`}</div>
   ${sz.map(x => `<div class="card"><h2>${esc(name(x))}</h2>${x.type === 'code' ? `<pre>${esc(lines(x.text))}</pre>` : toHtml(x.text)}</div>`).join('')}</div>
   <div class="actions"><button data-j="saved">Save</button><button data-j="unclear">I don't get it</button></div>`);
  k.lesson = id;
  const hs = k.querySelector('.hs'), tabs = [...k.querySelectorAll('.tabs button')];
  let page = 0, manual = false;
  const markSeen = () => { if (!lessonData(id).seen) { lessonData(id).seen = true; saveFlags(id, {seen: true}); renderList() } };
  let film;
  if (l.video) {
    const v = k.querySelector('video'); v.onended = markSeen;
    film = {start: () => v.play().catch(() => {}), stop: () => v.pause(), tick() {}};
  } else {
    const cs = k.querySelector('.scrub input'), button = k.querySelector('.play'), svg = k.querySelector('svg');
    const a = animation(l.scene, svg, k.querySelector('.caption'), cs); let running = false;
    const mark = () => { button.textContent = running ? '❚❚' : a.end ? '↻' : '▶'; button.setAttribute('aria-label', running ? 'Pause' : a.end ? 'Replay' : 'Play') };
    film = {
      start() { if (manual || a.end) return; running = true; mark() },
      stop() { running = false; mark() },
      tick(dt) { if (!running) return; a.draw(a.t + dt); if (a.end) { running = false; mark(); markSeen() } },
      toggle() { if (a.end) a.draw(0); running = !running; manual = !running; mark() }
    };
    button.onclick = svg.onclick = film.toggle;
    cs.oninput = () => { a.draw(cs.value / 1000 * a.total); mark(); if (a.end) { running = false; mark(); markSeen() } };
  }
  k.film = film; k.onVideo = () => page === 0;
  k.goTo = n => { n = Math.max(0, Math.min(tabs.length - 1, n)); hs.scrollTo({left: n * hs.clientWidth, behavior: reducedMotion.matches ? 'auto' : 'smooth'}) };
  k.page = () => page;
  tabs.forEach((f, i) => f.onclick = () => k.goTo(i));
  hs.onscroll = () => {
    const n = Math.round(hs.scrollLeft / hs.clientWidth); if (n === page) return; page = n;
    tabs.forEach((f, i) => f.setAttribute('aria-selected', i === n));
    const bar = tabs[n].parentNode; bar.scrollLeft = tabs[n].offsetLeft - bar.offsetLeft - 40;
    if (active === k) n ? film.stop() : film.start();
  };
  k.querySelectorAll('[data-j]').forEach(g => {
    const field = g.dataset.j; g.setAttribute('aria-pressed', !!lessonData(id)[field]);
    g.onclick = () => { lessonData(id)[field] = !lessonData(id)[field]; saveFlags(id, {[field]: lessonData(id)[field]}); feed.querySelectorAll('.k').forEach(x => x.lesson === id && x.querySelector(`[data-j=${field}]`)?.setAttribute('aria-pressed', lessonData(id)[field])); renderList() };
  });
  return k;
}

function quizCard(id, repeat) {
  const q = lessons[id].quiz;
  const k = elem('quiz', `<div class="tag">${repeat ? 'Quiz, second try' : 'Quiz'}</div><h1>${esc(q.question)}</h1>${q.answers.map(v => `<button class="answer">${esc(v)}</button>`).join('')}<p class="why" role="status"></p>`);
  const g = [...k.querySelectorAll('.answer')];
  const show = n => { g.forEach((x, i) => { x.disabled = true; if (i === q.correct - 1) x.classList.add('right'); else if (i === n) x.classList.add('wrong') });
    k.querySelector('.why').textContent = (n === q.correct - 1 ? 'Correct. ' : 'Not quite. You\'ll see this lesson again at the end of the course. ') + (q.explanation || '') };
  const before = progress.quiz[id];
  if (!repeat && before !== undefined && before < q.answers.length) show(before);
  g.forEach((x, i) => x.onclick = () => {
    progress.quiz[id] = i; const right = i === q.correct - 1; progress.right[id] = right; show(i);
    sync(Auth.api(`/api/progress/quiz/${encodeURIComponent(id)}`, {method: 'POST', body: {answer: i}}));
    if (!right) addReview(id); updateEnd();
  });
  return k;
}
const end = elem('end quiz', '<h1></h1><p></p><div class="actions"><button id="reset">Clear progress and start over</button></div>');
function addReview(id) { [lessonCard(id, true), quizCard(id, true)].forEach(k => { feed.insertBefore(k, end); observer.observe(k) }) }
function updateEnd() {
  const ids = order(), withQuiz = ids.filter(i => lessons[i]?.quiz), right = withQuiz.filter(i => progress.right[i]).length, watched = ids.filter(i => progress.lesson[i]?.seen).length;
  end.querySelector('h1').textContent = watched === ids.length && right === withQuiz.length ? 'All done' : 'This is the end, but some things are still open';
  end.querySelector('p').textContent = `Lessons watched: ${watched} of ${ids.length}. Quiz answers correct: ${right} of ${withQuiz.length}.`;
}

/* ---------- building the order ---------- */
const chapters = () => course.chapters;
const order = () => chapters().flatMap(f => f.lessons);
const observer = new IntersectionObserver(es => es.forEach(e => {
  if (!e.isIntersecting) { e.target.film?.stop(); if (active === e.target) active = null; return }
  active = e.target; if (active.film && active.onVideo()) active.film.start();
  if (active === end) updateEnd(); if (active.lesson && progress.where !== active.lesson) { progress.where = active.lesson; saveWhere(active.lesson) } renderList();
}), {root: feed, threshold: .6});

function parseAll() {
  lessons = {}; errors = {};
  for (const id of order()) { const l = course.lessons[id], h = Lesson.validate(l); h.length ? errors[id] = h : lessons[id] = l; texts[id] = JSON.stringify(l).toLocaleLowerCase('en') }
}
function build(target) {
  parseAll(); observer.disconnect(); active = null;
  const n = course.quizEvery || 3, ids = order(), out = []; let pending = [];
  ids.forEach((id, i) => { out.push(lessonCard(id)); if (lessons[id]?.quiz) pending.push(id); if ((i + 1) % n === 0 || i === ids.length - 1) { pending.forEach(x => out.push(quizCard(x))); pending = [] } });
  feed.replaceChildren(...out, end); [...feed.children].forEach(k => observer.observe(k));
  ids.filter(id => lessons[id]?.quiz && progress.right[id] === false).forEach(addReview);
  updateEnd(); renderList(); if (target) jumpTo(target, true);
}
function jumpTo(id, instant) { const k = [...feed.children].find(x => x.lesson === id); if (k) feed.scrollTo({top: k.offsetTop - feed.offsetTop, behavior: instant || reducedMotion.matches ? 'auto' : 'smooth'}) }
function move(d) { const h = feed.clientHeight; feed.scrollTo({top: (Math.round(feed.scrollTop / h) + d) * h, behavior: reducedMotion.matches ? 'auto' : 'smooth'}) }

function renderList() {
  const k = $('search').value.trim().toLocaleLowerCase('en');
  $('chapters').innerHTML = chapters().map(f => {
    const x = f.lessons.filter(id => !k || texts[id].includes(k));
    return x.length ? `<h2>${esc(f.title)}</h2>` + x.map(id => { const a = progress.lesson[id] || {}; return `<button class="lesson" data-id="${esc(id)}" aria-current="${active?.lesson === id}"><span>${esc(lessons[id]?.title || id)}</span><span class="mark">${[!lessons[id] && 'has errors', a.seen && 'done', a.saved && 'saved', a.unclear && 'unclear'].filter(Boolean).join(', ')}</span></button>` }).join('') : '';
  }).join('') || '<p>No matches.</p>';
}
$('chapters').onclick = e => { const b = e.target.closest('[data-id]'); if (b) { closeMenu(); jumpTo(b.dataset.id) } };
$('search').oninput = renderList;
const closeMenu = () => { $('list').classList.remove('open'); $('menu').setAttribute('aria-expanded', false) };
$('menu').onclick = () => $('menu').setAttribute('aria-expanded', $('list').classList.toggle('open'));
$('prev').onclick = () => move(-1); $('next').onclick = () => move(1);
end.querySelector('#reset').onclick = () => { progress = {lesson: {}, quiz: {}, right: {}}; sync(Auth.api('/api/progress', {method: 'DELETE'})); build(order()[0]) };
addEventListener('keydown', e => {
  if (/INPUT|TEXTAREA|SELECT/.test(e.target.tagName)) return;
  const f = {ArrowDown: () => move(1), ArrowUp: () => move(-1), ArrowRight: () => active?.goTo?.(active.page() + 1), ArrowLeft: () => active?.goTo?.(active.page() - 1), ' ': e.target.tagName !== 'BUTTON' && active?.film?.toggle}[e.key];
  if (f) { e.preventDefault(); f() }
});
let height = 0;
new ResizeObserver(() => { const h = feed.clientHeight; if (height && h !== height && active) feed.scrollTop = Math.round(feed.scrollTop / height) * h; height = h }).observe(feed);
requestAnimationFrame(function loop(t) { const dt = Math.min(.1, (t - lastTime) / 1000); lastTime = t; active?.film?.tick(dt); requestAnimationFrame(loop) });

/* ---------- start-up ---------- */
$('logout').onclick = () => Auth.logout();
(async () => {
  try {
    user = await Auth.init();
    $('who').textContent = 'Signed in as ' + user.name;
    const preview = new URLSearchParams(location.search).has('preview') && user.roles.includes('teacher');
    if (user.roles.includes('teacher')) $('teach').hidden = false;
    [course, progress] = await Promise.all([Auth.api('/api/course' + (preview ? '?preview=true' : '')), Auth.api('/api/progress')]);
    progress.lesson ??= {}; progress.quiz ??= {}; progress.right ??= {};
    $('course').textContent = course.title + (preview ? ' (preview with drafts)' : '');
    if (!order().length) { feed.replaceChildren(elem('end quiz', '<h1>No lessons yet</h1><p>Your teacher has not published any lessons.</p>')); return }
    const target = decodeURIComponent(location.hash.slice(1));
    build(order().includes(target) ? target : order().includes(progress.where) ? progress.where : null);
  } catch (e) {
    $('course').textContent = 'Could not load';
    feed.replaceChildren(elem('bad', `<h1>The course could not load</h1><pre>${esc(e.message)}</pre>`));
  }
})();
}
