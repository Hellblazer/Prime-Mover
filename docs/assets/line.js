// Draws the run of examples.Railway, and steps through its events
{
  const events = JSON.parse(document.getElementById('events').textContent)
    .map(e => ({...e, time: +e.time}));
  // Minutes from Harbour, by the slow train
  const stations = {Summit: 44, Mill: 33, Junction: 22, Market: 9, Harbour: 0};
  const last = events.at(-1).time;
  const trains = Map.groupBy ? Map.groupBy(events, e => e.train)
    : events.reduce((m, e) => m.set(e.train, [...(m.get(e.train) || []), e]), new Map());
  const svg = document.getElementById('line'), said = document.getElementById('said');
  const back = document.getElementById('back'), next = document.getElementById('next');
  let at = events.findIndex(e => e.time === 32);

  const draw = () => {
    const w = svg.clientWidth, h = svg.clientHeight, left = w < 560 ? 70 : 84, right = 18, top = 34, foot = 26;
    const x = t => left + t / last * (w - left - right);
    const y = s => top + (1 - stations[s] / 44) * (h - top - foot);
    const now = events[at];
    const path = list => 'M' + list.map(e => `${x(e.time)} ${y(e.station)}`).join('L');
    let out = Object.keys(stations).map(s =>
      `<line class="rail" x1="${left}" x2="${w - right}" y1="${y(s)}" y2="${y(s)}"/><text x="0" y="${y(s) + 5}">${s}</text>`).join('');
    // A tick for each time at which something happens
    out += [...new Set(events.map(e => e.time))].map(t =>
      `<line class="tick" x1="${x(t)}" x2="${x(t)}" y1="4" y2="12"/>`).join('');
    out += [0, 20, 40, 60, 80, 100].map(t =>
      `<text x="${x(t)}" y="${h - 3}" text-anchor="${t === last ? 'end' : 'middle'}">${t}</text>`).join('');
    for (const [name, list] of trains) {
      const fast = name === 'Express' || name === 'Mail' ? ' fast' : '';
      out += `<path class="train ahead${fast}" d="${path(list)}"/>`;
      // As far as it has come: up to its last event, and part of the way to the next
      const done = list.filter(e => events.indexOf(e) <= at), to = list[done.length];
      if (done.length) {
        const from = done.at(-1), part = to && to.time > from.time ? (now.time - from.time) / (to.time - from.time) : 0;
        const px = to ? x(now.time) : x(from.time);
        const py = to ? y(from.station) + part * (y(to.station) - y(from.station)) : y(from.station);
        out += `<path class="train${fast}" d="${path(done)}L${px} ${py}"/>`;
      }
      const first = list[0], up = first.station === 'Harbour';
      if (w >= 560) {
        out += `<text x="${x(first.time) + (up ? w * .036 : 0)}" y="${y(first.station) - 8}">${name}</text>`;
      }
    }
    out += `<line class="now" x1="${x(now.time)}" x2="${x(now.time)}" y1="4" y2="${h - foot + 8}"/>`;
    out += `<circle class="dot" cx="${x(now.time)}" cy="${y(now.station)}" r="8"/>`;
    svg.innerHTML = out;
    said.innerHTML = `<span><b>Minute ${now.time}.</b> ${now.train} ${now.event} ${now.event === 'arrives' ? 'at' : 'from'} ${now.station}.</span>`;
    back.disabled = at === 0;
    next.disabled = at === events.length - 1;
  };
  const go = by => { at = Math.min(events.length - 1, Math.max(0, at + by)); draw(); };
  back.addEventListener('click', () => go(-1));
  next.addEventListener('click', () => go(1));
  svg.addEventListener('pointerdown', e => {
    const box = svg.getBoundingClientRect(), left = box.width < 560 ? 70 : 84;
    const t = (e.clientX - box.left - left) / (box.width - left - 18) * last;
    at = events.reduce((best, each, i) => Math.abs(each.time - t) < Math.abs(events[best].time - t) ? i : best, 0);
    draw();
  });
  const size = new ResizeObserver(draw);
  size.observe(svg);
  draw();
}
