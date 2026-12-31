// The CSV records calls and replies. The steps between them explain the
// source in execution order, not every internal event of the scheduler.
function enableTrace(trace) {
  const lines = [...document.querySelectorAll('.model .line')];
  const find = text => lines.find(line => line.textContent.includes(text));
  const ask = find('server.ask()');
  const sleep = find('blockingSleep(40)');
  const reply = find('return Kronos.currentTime()');
  const refused = find('log("refused")');
  const wait = find('blockingSleep(pause)');
  const resume = find('pause *= 2');
  const stop = find('log("accepted")');
  // Keep the static example usable if the source or syntax highlighter changes.
  if (![ask, sleep, reply, refused, wait, resume, stop].every(Boolean)) return;

  const player = trace.querySelector('.player');
  const output = player.querySelector('output');
  const slider = player.querySelector('input');
  const cursor = trace.querySelector('.cursor');
  const play = player.querySelector('.play');
  const back = player.querySelector('.back');
  const next = player.querySelector('.next');
  const reset = player.querySelector('.reset');
  const attempts = [...trace.querySelectorAll('.attempt')];
  const steps = [];
  let current = 0;
  let timer;

  function link(element, label, index) {
    const button = document.createElement('button');
    button.type = 'button';
    button.setAttribute('aria-label', label);
    button.append(...element.childNodes);
    element.append(button);
    button.onclick = () => select(index);
  }

  trace.querySelectorAll('tbody tr').forEach((row, i) => {
    const attempt = attempts[i];
    const start = Number(attempt.querySelector('.ask').dataset.ms);
    const end = Number(attempt.querySelector('.reply').dataset.ms);
    const delay = Number(row.dataset.wait);
    const accepted = row.dataset.result === 'accepted';
    const add = (time, phase, source, column, text) =>
      steps.push({ time, phase, source, column, text, row, attempt, number: i + 1 }) - 1;

    const call = add(start, 'Ask', [ask, sleep], 1,
      `The client waits for a boolean. The server sleeps for ${end - start} ms, until ${end} ms.`);
    const answer = add(end, 'Reply', accepted ? [reply] : [reply, refused], 2,
      accepted ? `${end} > 500 is true. The client leaves the loop.`
               : `${end} > 500 is false. The client logs the refusal and will wait ${delay} ms.`);
    const outcome = accepted
      ? add(end, 'Stop', [stop], 3, 'The client logs acceptance and returns. No further time passes.')
      : add(end, 'Wait', [wait], 4,
        `The client sleeps for ${delay} ms. It will resume at ${end + delay} ms.`);
    if (!accepted) {
      add(end + delay, 'Resume', [resume], 4,
        `The client wakes and doubles pause to ${2 * delay} ms before calling again.`);
    }

    link(row.cells[1], `Ask at ${start} ms`, call);
    link(row.cells[2], `Reply at ${end} ms`, answer);
    link(row.cells[3], `${row.dataset.result} at ${end} ms`, accepted ? outcome : answer);
    if (!accepted) link(row.cells[4], `Wait ${delay} ms after attempt ${i + 1}`, outcome);
    // The table provides keyboard equivalents for the pointer targets.
    attempt.onclick = event => {
      if (event.target.closest('.ask')) select(call);
      else if (event.target.closest('.reply span')) select(answer);
      else if (event.target.closest('.reply')) select(outcome);
    };
  });

  // A source line can run several times. Prefer the selected attempt.
  for (const line of new Set(steps.flatMap(step => step.source))) {
    const button = document.createElement('button');
    button.type = 'button';
    button.append(...line.childNodes);
    line.append(button);
    button.onclick = () => {
      const matches = step => step.source.includes(line);
      const same = steps.findIndex(step => step.row === steps[current].row && matches(step));
      select(same >= 0 ? same : steps.findIndex(matches));
    };
  }

  function render(index) {
    current = index;
    const step = steps[index];
    const title = `${index + 1}/${steps.length} · ${step.phase}`;
    slider.value = index + 1;
    slider.setAttribute('aria-valuetext', `${title}, attempt ${step.number}, ${step.time} ms`);
    player.querySelector('.clock').textContent = step.time + ' ms';
    output.querySelector('b').textContent = title;
    output.querySelector('code').textContent = step.source[0].textContent.trim();
    output.querySelector('span').textContent = step.text;
    cursor.style.left = 100 * step.time / steps.at(-1).time + '%';
    for (const el of document.querySelectorAll('.model .current')) el.classList.remove('current');
    for (const el of [step.row, step.attempt, ...step.source]) el.classList.add('current');
    step.row.cells[step.column].classList.add('current');
    back.disabled = index === 0;
    next.disabled = index === steps.length - 1;
    if (next.disabled) pause();
  }

  function pause() {
    clearInterval(timer);
    timer = undefined;
    play.textContent = 'Play';
  }

  function select(index) {
    pause();
    render(index);
  }

  play.onclick = () => {
    if (timer) return pause();
    if (next.disabled) render(0);
    play.textContent = 'Pause';
    timer = setInterval(() => render(current + 1), 3200);
  };
  back.onclick = () => select(current - 1);
  next.onclick = () => select(current + 1);
  reset.onclick = () => select(0);
  slider.max = steps.length;
  slider.oninput = () => select(Number(slider.value) - 1);
  document.addEventListener('visibilitychange', () => { if (document.hidden) pause(); });
  render(0);
  player.hidden = cursor.hidden = trace.querySelector('.instructions').hidden = false;
}

enableTrace(document.querySelector('.trace'));
