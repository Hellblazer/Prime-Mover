// Lines of code that end in a comment with a number belong to that step: colour them, and put the number in front.
for (const code of document.querySelectorAll('.ways pre code')) {
  code.innerHTML = code.innerHTML.replace(/\n<\/span>/g, '</span>\n').trimEnd().split('\n').map(line => {
    const step = line.match(/\s*<span class="c1?">(?:\/\/|#) (\d)<\/span>/);
    return step ? `<span class="line step${step[1]}" data-step="${step[1]}">${line.replace(step[0], '')}</span>`
                : `<span class="line">${line || ' '}</span>`;
  }).join('');
}
