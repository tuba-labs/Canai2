const tour = document.querySelector('#tour');
const viewer = tour.querySelector('.shots');
const slides = Array.from(viewer.querySelectorAll('[data-slide]'));
const choices = tour.querySelector('.choices');
const caption = tour.querySelector('.caption');
const dialog = document.querySelector('dialog');
let current = 0;

function show(index) {
  current = (index + slides.length) % slides.length;
  slides.forEach((slide, i) => {
    slide.hidden = i !== current;
    choices.children[i].setAttribute('aria-pressed', String(i === current));
  });
  tour.querySelector('.position').textContent =
    (current + 1) + ' / ' + slides.length + '  ·  ' + slides[current].dataset.slide;
  tour.querySelector('.figure-number').textContent = `Fig. ${String(current + 1).padStart(2, '0')}`;
  caption.textContent = slides[current].querySelector('img').alt;
}

function enlarge() {
  const slide = slides[current];
  const image = dialog.querySelector('img');
  dialog.querySelector('strong').textContent = slide.dataset.slide;
  const original = slide.querySelector('img');
  image.width = Number(original.getAttribute('width'));
  image.src = slide.href;
  image.alt = original.alt;
  dialog.showModal();
  const full = dialog.querySelector('.full');
  full.scrollTo(0, 0);
}

slides.forEach((slide, i) => {
  const button = document.createElement('button');
  button.type = 'button';
  button.textContent = slide.dataset.slide;
  button.addEventListener('click', () => show(i));
  choices.append(button);
  slide.addEventListener('click', event => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    enlarge();
  });
});

tour.querySelector('.zoom').addEventListener('click', enlarge);
dialog.addEventListener('click', event => {
  if (event.target === dialog) dialog.close();
});

for (const button of tour.querySelectorAll('[data-step]')) {
  button.addEventListener('click', () => show(current + Number(button.dataset.step)));
}
tour.addEventListener('keydown', event => {
  if (event.altKey || event.metaKey || event.ctrlKey) return;
  if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
  event.preventDefault();
  show(current + (event.key === 'ArrowLeft' ? -1 : 1));
  if (choices.contains(event.target)) choices.children[current].focus();
  if (viewer.contains(event.target)) slides[current].focus();
});

let start;
viewer.addEventListener('touchstart', event => {
  start = event.touches.length === 1 ? event.touches[0] : null;
}, { passive: true });
viewer.addEventListener('touchend', event => {
  if (!start) return;
  const end = event.changedTouches[0];
  const dx = end.clientX - start.clientX;
  const dy = end.clientY - start.clientY;
  start = null;
  if (Math.abs(dx) > 45 && Math.abs(dx) > Math.abs(dy) * 1.5) {
    if (event.cancelable) event.preventDefault();
    show(current + (dx < 0 ? 1 : -1));
  }
}, { passive: false });

for (const link of document.querySelectorAll('[data-show]')) {
  link.addEventListener('click', event => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    show(slides.findIndex(slide => slide.dataset.slide === link.dataset.show));
    enlarge();
  });
}

show(0);
tour.querySelector('.toolbar').hidden = false;
