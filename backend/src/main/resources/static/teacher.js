/* The teacher page: chapters and lessons, the lesson editor, video upload, statistics. */
{
const $ = id => document.getElementById(id);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const path = slug => '/api/admin/lessons/' + encodeURIComponent(slug);
const VIDEO = {NONE: 'No video yet. Without one, the lesson plays its animation (the "scene" in the content).',
  PROCESSING: 'Processing the upload… This page updates by itself.', READY: 'Students see this video.', FAILED: 'Processing failed: '};
const TEMPLATE = {title: 'New lesson title', scene: {nodes: [{id: 'client', name: 'Client', icon: 'phone', x: 50, y: 14}, {id: 'server', name: 'Server', icon: 'server', x: 50, y: 74}], links: [['client', 'server']],
  steps: [{seconds: 4, caption: 'The client sends a request.', messages: [{from: 'client', to: 'server', text: 'request'}]}, {seconds: 4, caption: 'The server responds.', messages: [{from: 'server', to: 'client', text: 'response'}], state: {client: 'highlight'}}]},
  cards: [{type: 'summary', text: 'Put the **key point** here.'}], quiz: {question: 'Your question goes here?', answers: ['First', 'Second'], correct: 1, explanation: 'This is why.'}};

let course, current = null, saved = '', poll;

let toastTimer;
function say(s, error) { const t = $('toast'); t.textContent = s; t.className = error ? 'error' : ''; t.hidden = false; clearTimeout(toastTimer); toastTimer = setTimeout(() => t.hidden = true, error ? 8000 : 3000) }
const attempt = f => async (...a) => { try { return await f(...a) } catch (e) { say(e.message, true) } };
const dirty = () => current && $('json').value !== saved;
const leaveOk = () => !dirty() || confirm('You have unsaved changes in this lesson. Throw them away?');
addEventListener('beforeunload', e => { if (dirty()) e.preventDefault() });

/* ---------- small form dialog instead of prompt() ---------- */
function ask(title, fields, check) {
  $('askTitle').textContent = title; $('askError').textContent = '';
  $('askFields').innerHTML = fields.map(f => `<label>${esc(f.label)}<input type="text" name="${f.name}" value="${esc(f.value || '')}" placeholder="${esc(f.placeholder || '')}" required></label>`).join('');
  const d = $('ask');
  return new Promise(resolve => {
    $('askForm').onsubmit = e => {
      if (e.submitter?.value !== 'ok') return;
      const v = Object.fromEntries(fields.map(f => [f.name, d.querySelector(`[name=${f.name}]`).value.trim()]));
      const problem = check?.(v);
      if (problem) { e.preventDefault(); $('askError').textContent = problem; return }
      resolve(v);
    };
    d.onclose = () => resolve(null);
    d.showModal();
    d.querySelector('input')?.focus();
  });
}

/* ---------- chapters and lessons ---------- */
async function load() {
  course = await Auth.api('/api/admin/course');
  renderTree();
  if (current) {
    const l = find(current.slug);
    if (!l) close(); else { current = l; renderHeader() }
  }
}
const find = slug => course.chapters.flatMap(c => c.lessons).find(l => l.slug === slug);

function renderTree() {
  $('tree').innerHTML = course.chapters.map((c, i) => `<div class="chapter" data-chapter="${c.id}">
    <div class="chapter-head"><h2>${esc(c.title)}</h2>
     <button class="icon" data-act="addLesson" title="Add a lesson" aria-label="Add a lesson to ${esc(c.title)}">＋</button>
     <button class="icon" data-act="renameChapter" title="Rename" aria-label="Rename ${esc(c.title)}">✎</button>
     <button class="icon" data-act="chapterUp" title="Move up" aria-label="Move ${esc(c.title)} up" ${i ? '' : 'disabled'}>↑</button>
     <button class="icon" data-act="chapterDown" title="Move down" aria-label="Move ${esc(c.title)} down" ${i < course.chapters.length - 1 ? '' : 'disabled'}>↓</button>
     <button class="icon" data-act="deleteChapter" title="Delete chapter" aria-label="Delete ${esc(c.title)}" ${c.lessons.length ? 'disabled' : ''}>✕</button>
    </div>
    ${c.lessons.map((l, j) => `<div class="lesson" data-slug="${esc(l.slug)}" aria-current="${current?.slug === l.slug}">
      <button data-act="open"><span>${esc(l.title)}</span><span class="meta"><span class="${l.published ? 'live' : 'draft'}">${l.published ? 'Published' : 'Draft'}</span>${l.videoStatus !== 'NONE' ? ' · video ' + l.videoStatus.toLowerCase() : ''}</span></button>
      <button class="icon" data-act="lessonUp" aria-label="Move up" ${j ? '' : 'disabled'}>↑</button>
      <button class="icon" data-act="lessonDown" aria-label="Move down" ${j < c.lessons.length - 1 ? '' : 'disabled'}>↓</button>
    </div>`).join('') || '<p class="meta" style="color:var(--soft);font-size:14px;margin:4px 8px">No lessons yet.</p>'}
  </div>`).join('');
}

$('tree').onclick = attempt(async e => {
  const b = e.target.closest('[data-act]'); if (!b || b.disabled) return;
  const chapter = +b.closest('[data-chapter]').dataset.chapter, slug = b.closest('[data-slug]')?.dataset.slug;
  const act = {
    open: () => leaveOk() && open(slug),
    lessonUp: () => Auth.api(path(slug) + '/move', {method: 'POST', body: {direction: -1}}).then(load),
    lessonDown: () => Auth.api(path(slug) + '/move', {method: 'POST', body: {direction: 1}}).then(load),
    chapterUp: () => Auth.api(`/api/admin/chapters/${chapter}/move`, {method: 'POST', body: {direction: -1}}).then(load),
    chapterDown: () => Auth.api(`/api/admin/chapters/${chapter}/move`, {method: 'POST', body: {direction: 1}}).then(load),
    async renameChapter() {
      const v = await ask('Rename chapter', [{name: 'title', label: 'Title', value: course.chapters.find(c => c.id === chapter).title}]);
      if (v) { await Auth.api(`/api/admin/chapters/${chapter}`, {method: 'PUT', body: v}); await load() }
    },
    async deleteChapter() {
      if (!confirm('Delete this empty chapter?')) return;
      await Auth.api(`/api/admin/chapters/${chapter}`, {method: 'DELETE'}); await load();
    },
    async addLesson() {
      if (!leaveOk()) return;
      const v = await ask('New lesson', [
        {name: 'slug', label: 'Lesson id (stays in links, cannot change later)', placeholder: '06-two-phase-commit'},
        {name: 'title', label: 'Title', placeholder: 'Two-phase commit'}],
        v => /^[a-z0-9][a-z0-9-]{0,62}$/.test(v.slug) ? null : 'Use lowercase letters, digits and hyphens only.');
      if (!v) return;
      await Auth.api('/api/admin/lessons', {method: 'POST', body: {chapterId: chapter, slug: v.slug, content: {...TEMPLATE, title: v.title}}});
      await load(); open(v.slug);
    }
  }[b.dataset.act];
  await act?.();
});

$('newChapter').onclick = attempt(async () => {
  const v = await ask('New chapter', [{name: 'title', label: 'Title', placeholder: 'Coordination'}]);
  if (v) { await Auth.api('/api/admin/chapters', {method: 'POST', body: v}); await load() }
});

/* ---------- the lesson editor ---------- */
function open(slug) {
  current = find(slug); if (!current) return;
  saved = JSON.stringify(current.content, null, 2);
  $('json').value = saved;
  $('nothing').hidden = true; $('editor').hidden = false;
  $('videoFile').value = ''; $('captionsFile').value = '';
  renderHeader(); renderTree(); check();
  history.replaceState(null, '', '#' + encodeURIComponent(slug));
}
function close() { current = null; $('editor').hidden = true; $('nothing').hidden = false; history.replaceState(null, '', location.pathname) }

function renderHeader() {
  const l = current;
  $('title').textContent = l.title;
  $('slug').textContent = `Lesson id: ${l.slug} · last changed ${new Date(l.updatedAt).toLocaleString()}`;
  $('chapter').innerHTML = course.chapters.map(c => `<option value="${c.id}" ${c.id === l.chapterId ? 'selected' : ''}>${esc(c.title)}</option>`).join('');
  $('publish').textContent = l.published ? 'Unpublish' : 'Publish';
  $('publish').className = l.published ? '' : 'primary';
  $('publish').title = !l.published && l.problems.length ? 'Fix first: ' + l.problems.join(' ') : '';
  $('preview').href = `index.html?preview=1#${encodeURIComponent(l.slug)}`;
  $('videoStatus').textContent = VIDEO[l.videoStatus] + (l.videoStatus === 'FAILED' ? l.videoError || '' : '');
  $('videoStatus').className = 'status' + (l.videoStatus === 'FAILED' ? ' error' : '');
  const v = $('video');
  if (l.video) { if (v.getAttribute('src') !== l.video) v.src = l.video; v.hidden = false } else { v.removeAttribute('src'); v.hidden = true }
  $('captionsStatus').textContent = l.captions ? 'Captions are on.' : 'No captions. Videos should have them: many students watch without sound.';
  $('removeCaptions').hidden = !l.captions;
  clearTimeout(poll);
  if (l.videoStatus === 'PROCESSING') poll = setTimeout(attempt(refresh), 3000);
}
async function refresh() {
  if (!current) return;
  const before = current.videoStatus, l = await Auth.api(path(current.slug));
  Object.assign(find(l.slug), l); current = find(l.slug);
  renderHeader();
  if (before !== l.videoStatus) { renderTree(); say(l.videoStatus === 'READY' ? 'The video is ready.' : 'Video status: ' + l.videoStatus.toLowerCase(), l.videoStatus === 'FAILED') }
}

/** Live check while typing: the same rules the server applies. */
function check() {
  const r = Lesson.parse($('json').value, {draft: !current.published || current.videoStatus === 'READY'});
  const left = r.l && ['video', 'captionsFile'].filter(k => k in r.l);
  const h = [...r.h, ...(left || []).map(k => `"${k}" is set by the server. Upload the file instead.`)];
  $('state').textContent = h.length ? h.join('\n') : dirty() ? 'No errors. Not saved yet.' : 'Saved.';
  $('state').className = 'status' + (h.length ? ' error' : '');
  $('save').disabled = !!h.length || !dirty();
  $('revert').disabled = !dirty();
  return r;
}
$('json').oninput = check;
$('json').onkeydown = e => {
  if ((e.metaKey || e.ctrlKey) && e.key === 's') { e.preventDefault(); if (!$('save').disabled) $('save').click() }
  if (e.key === 'Tab' && !e.shiftKey) { e.preventDefault(); document.execCommand('insertText', false, '  ') }
};

$('save').onclick = attempt(async () => {
  const r = check(); if (r.h.length) return;
  const l = await Auth.api(path(current.slug), {method: 'PUT', body: {content: r.l}});
  Object.assign(find(l.slug), l); current = find(l.slug);
  saved = JSON.stringify(l.content, null, 2); $('json').value = saved;
  renderHeader(); renderTree(); check(); say('Saved.');
});
$('revert').onclick = () => { $('json').value = saved; check() };

$('publish').onclick = attempt(async () => {
  if (dirty()) return say('Save your changes first.', true);
  const l = await Auth.api(path(current.slug) + '/published', {method: 'PUT', body: {published: !current.published}});
  Object.assign(find(l.slug), l); current = find(l.slug);
  renderHeader(); renderTree(); check(); say(l.published ? 'Published. Students see it now.' : 'Unpublished. Only teachers see it.');
});
$('chapter').onchange = attempt(async () => {
  await Auth.api(path(current.slug) + '/chapter', {method: 'PUT', body: {chapterId: +$('chapter').value}}); await load();
});
$('delete').onclick = attempt(async () => {
  if (!confirm(`Delete "${current.title}"? Its progress and quiz answers go too. This cannot be undone.`)) return;
  await Auth.api(path(current.slug), {method: 'DELETE'}); saved = $('json').value; close(); await load(); say('Deleted.');
});

/* ---------- uploads: XHR, because fetch() can't report upload progress ---------- */
async function upload(url, file, bar) {
  const token = await Auth.token(), form = new FormData(); form.append('file', file);
  return new Promise((resolve, reject) => {
    const x = new XMLHttpRequest(); x.open('POST', url); x.setRequestHeader('Authorization', 'Bearer ' + token);
    if (bar) { bar.hidden = false; bar.value = 0; x.upload.onprogress = e => e.lengthComputable && (bar.value = e.loaded / e.total) }
    x.onload = () => { if (bar) bar.hidden = true; let d = null; try { d = JSON.parse(x.responseText) } catch {}
      x.status < 300 ? resolve(d) : reject(Error(d?.errors?.join('\n') || 'Upload failed: ' + x.status)) };
    x.onerror = () => { if (bar) bar.hidden = true; reject(Error('Upload failed: the connection broke.')) };
    x.send(form);
  });
}
$('upload').onclick = attempt(async () => {
  const f = $('videoFile').files[0]; if (!f) return say('Choose a video file first.', true);
  $('upload').disabled = true;
  try {
    const l = await upload(path(current.slug) + '/video', f, $('uploadBar'));
    Object.assign(find(l.slug), l); current = find(l.slug); $('videoFile').value = '';
    renderHeader(); renderTree(); say('Uploaded. Processing has started.');
  } finally { $('upload').disabled = false }
});
$('uploadCaptions').onclick = attempt(async () => {
  const f = $('captionsFile').files[0]; if (!f) return say('Choose a .vtt file first.', true);
  const l = await upload(path(current.slug) + '/captions', f);
  Object.assign(find(l.slug), l); current = find(l.slug); $('captionsFile').value = '';
  renderHeader(); say('Captions uploaded.');
});
$('removeCaptions').onclick = attempt(async () => {
  const l = await Auth.api(path(current.slug) + '/captions', {method: 'DELETE'});
  Object.assign(find(l.slug), l); current = find(l.slug); renderHeader();
});

/* ---------- statistics ---------- */
const pct = (a, b) => b ? Math.round(a / b * 100) + '%' : '–';
async function stats() {
  const rows = await Auth.api('/api/admin/stats');
  $('statsBody').innerHTML = rows.map(r => `<tr><td>${esc(r.title || r.slug)}</td><td>${r.seen}</td><td>${r.saved}</td>
    <td class="${r.unclear && r.unclear >= r.seen / 4 ? 'warn' : ''}">${r.unclear}</td><td>${r.answered}</td>
    <td class="${r.answered >= 3 && r.firstCorrect / r.answered < .5 ? 'warn' : ''}">${pct(r.firstCorrect, r.answered)}</td></tr>`).join('')
    || '<tr><td colspan="6">No lessons yet.</td></tr>';
}
/* ---------- students: by Neptun code and id, the names stay in the database ---------- */
const shortId = id => id.slice(0, 8);
const when = t => t ? new Date(t).toLocaleString() : '–';
const bar = (a, b) => `<span class="bar" aria-hidden="true"><i style="width:${b ? Math.min(100, a / b * 100) : 0}%"></i></span>`;
const teacherTag = u => u.teacher ? '<span class="tag">teacher</span>' : '';

async function students() {
  $('studentDetail').hidden = true; $('studentList').hidden = false;
  const r = await Auth.api('/api/admin/users');
  $('studentsBody').innerHTML = r.users.map(u => `<tr>
    <td><button data-user="${esc(u.id)}">${esc(u.neptun || 'no code')}</button>${teacherTag(u)}</td>
    <td class="id" title="${esc(u.id)}">${esc(shortId(u.id))}</td>
    <td>${bar(u.seen, r.publishedLessons)}${u.seen} / ${r.publishedLessons}</td><td>${u.saved}</td>
    <td class="${u.unclear ? 'warn' : ''}">${u.unclear}</td><td>${u.answered}</td>
    <td class="${u.answered >= 3 && u.correct / u.answered < .5 ? 'warn' : ''}">${pct(u.correct, u.answered)}</td>
    <td>${when(u.lastActive)}</td></tr>`).join('')
    || '<tr><td colspan="8">No students yet. They appear here once they open the app.</td></tr>';
}
$('studentsBody').onclick = e => { const b = e.target.closest('[data-user]'); if (b) attempt(student)(b.dataset.user) };
$('backToStudents').onclick = () => { history.replaceState(null, '', location.pathname); attempt(students)() };

async function student(id) {
  const r = await Auth.api('/api/admin/users/' + encodeURIComponent(id)), u = r.user;
  $('studentList').hidden = true; $('studentDetail').hidden = false;
  $('studentTitle').innerHTML = `<span class="mono">${esc(u.neptun || 'No Neptun code')}</span>${teacherTag(u)}`;
  const at = r.lessons.find(l => l.slug === r.where);
  $('studentMeta').innerHTML = `ID <span class="mono">${esc(u.id)}</span> · last active ${esc(when(u.lastActive))}${at ? ' · now at “' + esc(at.title) + '”' : ''}`;
  const firstTry = r.lessons.filter(l => l.attempts).length, firstRight = r.lessons.filter(l => l.firstCorrect).length;
  $('studentSummary').innerHTML = [
    [`${u.seen} / ${r.publishedLessons}`, 'lessons watched'], [pct(u.correct, u.answered), `right of ${u.answered} quizzes`],
    [pct(firstRight, firstTry), 'right on first try'], [u.unclear, "didn't get it"], [u.saved, 'saved']]
    .map(([n, t]) => `<div><b>${esc(n)}</b><span>${esc(t)}</span></div>`).join('');
  const quiz = l => !l.attempts ? '<td class="no">–</td>'
    : l.firstCorrect ? '<td class="yes">Right first try</td>'
    : l.lastCorrect ? '<td>Right on a later try</td>'
    : '<td class="warn">Wrong</td>';
  const mark = (v, warn) => `<td class="${v ? (warn ? 'warn' : 'yes') : 'no'}">${v ? '✓' : '–'}</td>`;
  let chapter = null;
  $('studentBody').innerHTML = r.lessons.map(l => (l.chapter !== chapter ? `<tr><td class="chapterRow" colspan="6">${esc(chapter = l.chapter)}</td></tr>` : '')
    + `<tr><td>${esc(l.title || l.slug)}${l.published ? '' : '<span class="tag">draft</span>'}</td>${mark(l.seen)}${mark(l.saved)}${mark(l.unclear, true)}${quiz(l)}<td>${l.attempts || ''}</td></tr>`).join('');
  history.replaceState(null, '', '#student=' + encodeURIComponent(id));
}

const VIEWS = {lessons: ['tabLessons', 'lessonsView'], stats: ['tabStats', 'statsView', stats], students: ['tabStudents', 'studentsView', students]};
function tab(which, load = true) {
  if (which !== 'lessons' && !leaveOk()) return;
  for (const [k, [t, v]] of Object.entries(VIEWS)) { $(t).setAttribute('aria-selected', k === which); $(v).hidden = k !== which }
  if (load && VIEWS[which][2]) attempt(VIEWS[which][2])();
}
$('tabLessons').onclick = () => tab('lessons');
$('tabStats').onclick = () => tab('stats');
$('tabStudents').onclick = () => tab('students');
$('logout').onclick = () => leaveOk() && Auth.logout();

/* ---------- start-up ---------- */
(async () => {
  try {
    const user = await Auth.init();
    if (!user.roles.includes('teacher')) {
      document.querySelector('.app').innerHTML = '<main><h1>This page is for teachers</h1><p><a class="btn" href="index.html">Back to the lessons</a></p></main>';
      return;
    }
    await load();
    const hash = decodeURIComponent(location.hash.slice(1));
    if (hash.startsWith('student=')) { tab('students', false); await student(hash.slice(8)) }
    else if (hash && find(hash)) open(hash);
  } catch (e) { say(e.message, true) }
})();
}
