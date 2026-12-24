// How the window looks, as the core says (the look role): the theme, contrast, motion, focus, spacing, font and list
// density as data attributes on <html> for style.css, the accent and the text size as properties. SYSTEM leaves the
// browser's own media queries in charge. A new language reloads the page: the core keeps the place, so it comes back.
const FLAGS = [['focus', 'strongFocus'], ['spacing', 'wideSpacing'], ['font', 'readableFont'], ['compact', 'compactList']];

export function apply(look) {
  const root = document.documentElement;
  root.dataset.theme = look.theme;
  root.dataset.contrast = look.highContrast;
  root.dataset.motion = look.reduceMotion;
  for (const [name, field] of FLAGS) {
    if (look[field]) root.dataset[name] = 'on';
    else delete root.dataset[name];
  }
  root.style.setProperty('--accent', look.accent);
  root.style.fontSize = (look.textScale * 100) + '%';
  if (root.lang && look.language !== root.lang) location.reload();
}
