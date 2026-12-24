/* Checks a lesson file and explains what is wrong, so a mistake gives a readable
   message instead of a blank screen. Used by the app and by the teacher page; the
   server repeats the important checks (LessonValidator.java). */
const Lesson = (() => {
  const STATES = ['ok', 'warn', 'highlight', 'down', 'hidden'];

  /** draft: a lesson still being written may lack its scene or video. */
  function validate(l, {draft = false} = {}) {
    const h = [];
    if (!l || typeof l !== 'object' || Array.isArray(l)) return ['The file must be one { … } object.'];
    if (!l.title) h.push('"title" is missing.');
    if (!draft && !l.video && !l.scene) h.push('Add a "scene" (animation) or upload a video.');
    if (l.scene) {
      const e = l.scene.nodes, s = l.scene.steps, ids = new Set();
      if (!Array.isArray(e) || !e.length) h.push('The "nodes" list of the scene is empty.');
      else e.forEach(x => {
        if (!x.id) h.push('A node has no "id".');
        else if (ids.has(x.id)) h.push(`This node appears twice: "${x.id}".`);
        ids.add(x.id);
        if (!Number.isFinite(x.x) || !Number.isFinite(x.y)) h.push(`"${x.id}": "x" and "y" must be numbers from 0 to 100.`);
      });
      const ref = (id, where) => ids.has(id) || h.push(`${where}: no such node: "${id}".`);
      const vk = new Set();
      (l.scene.links || []).forEach(v => { vk.add(v[0] + '-' + v[1]); ref(v[0], 'links'); ref(v[1], 'links') });
      if (!Array.isArray(s) || !s.length) h.push('The "steps" list of the scene is empty.');
      else s.forEach((p, i) => {
        const where = `Step ${i + 1}`;
        if (!(p.seconds > 0)) h.push(`${where}: "seconds" must be a positive number.`);
        (p.messages || []).forEach(u => { ref(u.from, where); ref(u.to, where) });
        Object.entries(p.state || {}).forEach(([k, a]) => { ref(k, where); STATES.includes(a) || h.push(`${where}: unknown state "${a}". Use one of: ${STATES.join(', ')}.`) });
        Object.keys(p.value || {}).forEach(k => ref(k, where));
        Object.keys(p.linkState || {}).forEach(k => vk.has(k) || h.push(`${where}: no such link: "${k}".`));
      });
    }
    if (l.cards && !Array.isArray(l.cards)) h.push('"cards" must be a list: [ … ].');
    if (l.quiz) {
      const v = l.quiz.answers;
      if (!l.quiz.question) h.push('The quiz has no "question".');
      if (!Array.isArray(v) || v.length < 2) h.push('The quiz needs at least two answers.');
      else if (!(Number.isInteger(l.quiz.correct) && l.quiz.correct >= 1 && l.quiz.correct <= v.length)) h.push(`In the quiz, "correct" must be a position from 1 to ${v.length}.`);
    }
    return h;
  }

  function parse(text, options) {
    try { const l = JSON.parse(text); return {l, h: validate(l, options)} }
    catch (e) { return {h: ['Invalid JSON, often a missing comma or quote: ' + e.message]} }
  }

  return {validate, parse, STATES};
})();
