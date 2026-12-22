/* The demo page: loads a font with font-engine (globalThis.fontengine, from showcase.js) and shows what it reads and draws. */
(() => {
'use strict';

const FONTS = [
  {file: 'fonts/OpenSans-wdth-wght.ttf', name: 'Open Sans', format: 'TTF', note: 'TrueType outlines, variable in width and weight'},
  {file: 'fonts/OpenRunde-Regular.otf', name: 'Open Runde', format: 'OTF', note: 'PostScript outlines (CFF)'},
  {file: 'fonts/Alegreya-wght.woff', name: 'Alegreya', format: 'WOFF', note: 'compressed with zlib, variable in weight'},
  {file: 'fonts/JetBrainsMono-wght.woff2', name: 'JetBrains Mono', format: 'WOFF2', note: 'compressed with Brotli, variable in weight'},
];

const SETS = [
  {name: 'Latin', text: 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyzÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞßàáâãäåæçèéêëìíîïðñòóôõöøùúûüýþÿ'
      + 'ĀāĂăĄąĆćČčĎďĐđĒēĖėĘęĚěĢģĪīĮįĶķĹĺĻļĽľŁłŃńŅņŇňŐőŒœŔŕŘřŚśŠšŤťŪūŮůŰűŲųŸŹźŻżŽžȘșȚțẞ'},
  {name: 'Greek', text: 'ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩαβγδεζηθικλμνξοπρσςτυφχψωΆΈΉΊΌΎΏάέήίόύώϊϋΐΰ'},
  {name: 'Cyrillic', text: 'АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯабвгдежзийклмнопрстуфхцчшщъыьэюяЀЁЂЃЄЅІЇЈЉЊЋЌЍЎЏѐёђѓєѕіїјљњћќѝўџ'},
  {name: 'Figures and signs', text: '0123456789!"#$%&\'()*+,-./:;<=>?@[\\]^_`{|}~€£¥¢§¶©®™°±×÷–—‘’‚“”„…•‹›«»№−'},
  {name: 'All glyphs, by number', all: true},
];

const PAGE = 96;
const fe = globalThis.fontengine;
const $ = (id) => document.getElementById(id);

const state = {
  base: null,
  demo: null,
  info: null,
  values: {},
  tab: 'metrics',
  set: 0,
  page: 0,
  chosen: null,
  zoom: 1,
};

const ZOOMS = [1, 1.5, 2, 3, 4, 6, 8, 12, 16];

let dictionary = null;

/** The bytes of a file, one in each char, as font-engine takes them. */
function binary(buffer) {
  const bytes = new Uint8Array(buffer);
  let s = '';
  for (let i = 0; i < bytes.length; i += 32768) {
    s += String.fromCharCode.apply(null, bytes.subarray(i, i + 32768));
  }
  return s;
}

/** Brotli's dictionary, which only WOFF2 needs: loaded once, the first time. */
async function dictionaryFor(file) {
  if (!file.startsWith('wOF2')) {
    return null;
  }
  if (dictionary === null) {
    const response = await fetch('brotli-dictionary.bin');
    dictionary = binary(await response.arrayBuffer());
  }
  return dictionary;
}

async function open(buffer) {
  const file = binary(buffer);
  const start = performance.now();
  const demo = fe.open(file, await dictionaryFor(file));
  const info = JSON.parse(demo.info());
  return {demo, info, ms: performance.now() - start, bytes: buffer.byteLength};
}

function status(text, error) {
  $('status').textContent = text;
  $('status').classList.toggle('error', !!error);
}

function kB(bytes) {
  return bytes < 1024 ? bytes + ' B' : (bytes / 1024).toFixed(0) + ' kB';
}

async function choose(index, buffer, name) {
  document.querySelectorAll('.font-card').forEach((card, i) => card.setAttribute('aria-checked', String(i === index)));
  try {
    if (!buffer) {
      buffer = await (await fetch(FONTS[index].file)).arrayBuffer();
    }
    const opened = await open(buffer);
    state.base = opened.demo;
    state.demo = opened.demo;
    state.info = opened.info;
    state.values = {};
    state.page = 0;
    state.chosen = null;
    status(`${name || FONTS[index].name}: ${opened.info.format}, ${kB(opened.bytes)}, ${opened.info.glyphCount} glyphs, read in ${opened.ms.toFixed(1)} ms.`);
    axes();
    render();
  } catch (e) {
    status(`This file could not be read: ${fe.message(e)}`, true);
  }
}

/** One card per font, its name drawn in it by font-engine. */
async function cards() {
  const box = $('fonts');
  FONTS.forEach((font, i) => {
    const card = document.createElement('button');
    card.className = 'font-card';
    card.setAttribute('role', 'radio');
    card.setAttribute('aria-checked', 'false');
    card.innerHTML = `<span class="badge">${font.format}</span><span class="preview"></span>`
      + `<span class="name">${font.name}</span><span class="meta">${font.note}</span>`;
    card.addEventListener('click', () => choose(i));
    box.append(card);
  });
  const own = document.createElement('label');
  own.className = 'font-card own';
  own.innerHTML = '<span class="name">Your own font</span><span class="meta">TTF, OTF, TTC, WOFF or WOFF2; it stays in your browser</span>'
    + '<input type="file" accept=".ttf,.otf,.ttc,.woff,.woff2" hidden>';
  own.querySelector('input').addEventListener('change', async (event) => {
    const file = event.target.files[0];
    if (file) {
      await choose(-1, await file.arrayBuffer(), file.name);
    }
  });
  box.append(own);
  await choose(0);
  for (let i = 0; i < FONTS.length; i++) {
    try {
      const {demo} = await open(await (await fetch(FONTS[i].file)).arrayBuffer());
      box.children[i].querySelector('.preview').innerHTML = JSON.parse(demo.text(FONTS[i].name, 28, '', '', false)).svg
        .replace(/<line [^>]*\/>/g, '');
    } catch (e) {
      box.children[i].querySelector('.preview').textContent = fe.message(e);
    }
  }
}

/** A slider for each axis of a variable font. */
function axes() {
  const box = $('axes');
  box.replaceChildren();
  $('axes-section').hidden = state.info.axes.length === 0;
  for (const axis of state.info.axes) {
    const label = document.createElement('label');
    const step = axis.max - axis.min > 20 ? 1 : 0.1;
    label.innerHTML = `<span>${axis.tag}</span><input type="range" min="${axis.min}" max="${axis.max}" step="${step}" value="${axis.default}">`
      + `<output>${axis.default}</output>`;
    const input = label.querySelector('input');
    input.addEventListener('input', () => {
      label.querySelector('output').textContent = input.value;
      state.values[axis.tag] = Number(input.value);
      later(() => {
        let demo = state.base;
        for (const [tag, value] of Object.entries(state.values)) {
          demo = demo.withAxis(tag, value);
        }
        state.demo = demo;
        state.info = JSON.parse(demo.info());
        render();
      });
    });
    box.append(label);
  }
}

let pending = null;

/** Runs the last of several calls once per frame, so that sliders stay smooth. */
function later(run) {
  if (pending === null) {
    requestAnimationFrame(() => {
      const last = pending;
      pending = null;
      last();
    });
  }
  pending = run;
}

function render() {
  if (!state.demo) {
    return;
  }
  ({metrics, metadata, glyphs, text})[state.tab]();
}

function rows(table, entries) {
  table.innerHTML = entries.map(([name, value, em]) => `<tr><th scope="row">${name}</th><td class="num">${value}</td>`
    + `<td class="num">${em === undefined ? '' : em}</td></tr>`).join('');
}

function metrics() {
  const info = state.info;
  $('metrics-drawing').innerHTML = state.demo.metrics($('metrics-text').value, Number($('metrics-size').value));
  const em = (v) => (v / info.unitsPerEm).toFixed(3) + ' em';
  rows($('metrics-table'), [
    ['Units per em', info.unitsPerEm],
    ['Ascent', info.ascent, em(info.ascent)],
    ['Cap height', info.capHeight, em(info.capHeight)],
    ['x-height', info.xHeight, em(info.xHeight)],
    ['Descent', info.descent, em(info.descent)],
    ['Line gap', info.lineGap, em(info.lineGap)],
    ['Line height', info.ascent - info.descent + info.lineGap, em(info.ascent - info.descent + info.lineGap)],
    ['Glyphs', info.glyphCount],
  ]);
}

const NAMES = [['fullName', 'Full name'], ['family', 'Family'], ['style', 'Style'], ['version', 'Version'],
  ['postScriptName', 'PostScript name'], ['designer', 'Designer'], ['manufacturer', 'Maker'], ['designerUrl', 'Designer\'s site'],
  ['vendorUrl', 'Maker\'s site'], ['copyright', 'Copyright'], ['trademark', 'Trademark'], ['license', 'License'],
  ['licenseUrl', 'License URL'], ['description', 'Description'], ['sampleText', 'Sample text']];

function escape(text) {
  return String(text).replace(/[&<>"]/g, (c) => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;'})[c]);
}

function linked(text) {
  const safe = escape(text);
  return /^https?:\/\/\S+$/.test(text) ? `<a href="${safe}" rel="noopener">${safe}</a>` : safe;
}

function metadata() {
  const info = state.info;
  const entries = [['Format', info.format]];
  for (const [key, name] of NAMES) {
    if (info[key]) {
      entries.push([name, linked(info[key])]);
    }
  }
  entries.push(['Weight', info.weight], ['Italic', info.italic ? 'yes' : 'no'],
    ['Axes', info.axes.length === 0 ? 'none' : info.axes.map((a) => `${a.tag} ${a.min}–${a.max}, default ${a.default}`).join('; ')],
    ['Color palettes', info.palettes]);
  $('metadata-names').innerHTML = entries.map(([name, value]) => `<dt>${name}</dt><dd>${value}</dd>`).join('');
  $('metadata-tables').innerHTML = Object.entries(info.tables)
    .map(([tag, size]) => `<span class="chip" title="${size} bytes">${escape(tag)}<span>${kB(size)}</span></span>`).join('');
}

/** The glyphs to show: those of the characters of a set, or a page of all, by number. */
function chosenGlyphs() {
  const set = SETS[state.set];
  if (set.all) {
    const count = state.demo.glyphCount();
    const from = state.page * PAGE;
    $('pager').hidden = false;
    $('page').textContent = `${from}–${Math.min(count, from + PAGE) - 1} of ${count}`;
    $('prev').disabled = state.page === 0;
    $('next').disabled = from + PAGE >= count;
    return Array.from({length: Math.min(PAGE, count - from)}, (_, i) => ({glyph: from + i, label: `#${from + i}`}));
  }
  $('pager').hidden = true;
  return Array.from(set.text).map((c) => {
    const code = c.codePointAt(0);
    return {glyph: state.demo.glyphOf(code), character: c,
      label: `${c} U+${code.toString(16).toUpperCase().padStart(4, '0')}`};
  });
}

function glyphs() {
  const grid = $('grid');
  grid.replaceChildren();
  const all = chosenGlyphs();
  for (const g of all) {
    const cell = document.createElement('button');
    cell.className = 'cell' + (g.glyph === 0 && g.character ? ' missing' : '');
    cell.setAttribute('aria-pressed', String(state.chosen !== null && state.chosen.label === g.label));
    cell.title = g.glyph === 0 && g.character ? `${g.label}: not in this font` : g.label;
    cell.innerHTML = state.demo.glyph(g.glyph, 48, false) + `<span class="label">${escape(g.label)}</span>`;
    cell.addEventListener('click', () => {
      state.chosen = g;
      grid.querySelectorAll('.cell').forEach((c) => c.setAttribute('aria-pressed', String(c === cell)));
      detail();
    });
    grid.append(cell);
  }
  if (state.chosen === null || !all.some((g) => g.label === state.chosen.label)) {
    state.chosen = all.find((g) => g.glyph !== 0) || all[0] || null;
    if (state.chosen) {
      grid.querySelector(`.cell:nth-child(${all.indexOf(state.chosen) + 1})`).setAttribute('aria-pressed', 'true');
    }
  }
  detail();
}

function detail() {
  const g = state.chosen;
  if (!g) {
    $('detail').replaceChildren();
    return;
  }
  const missing = g.glyph === 0 && g.character;
  const box = $('detail').querySelector('.zoom-box');
  const keep = box ? [box.scrollLeft, box.scrollTop, box.clientWidth, box.clientHeight] : null;
  $('detail').innerHTML = `<h2>${escape(g.label)}${g.character ? ` · glyph ${g.glyph}` : ''}${missing ? ' · not in this font' : ''}</h2>`
    + '<div class="zoom-bar"><button class="button" data-zoom="-1" aria-label="Zoom out">−</button>'
    + `<span>${Math.round(state.zoom * 100)} %</span>`
    + '<button class="button" data-zoom="1" aria-label="Zoom in">+</button>'
    + '<button class="button" data-zoom="0">Fit</button></div>'
    + `<div class="zoom-box${state.zoom === 1 ? ' fit' : ''}">${state.demo.glyph(g.glyph, 240 * state.zoom, true)}</div>`
    + '<p class="status">Filled dots are on the outline, hollow ones control its curves. '
    + 'Zoom with ⌘ or Ctrl and the wheel, move by dragging.</p>';
  for (const button of $('detail').querySelectorAll('[data-zoom]')) {
    const step = Number(button.dataset.zoom);
    button.disabled = step < 0 && state.zoom === ZOOMS[0] || step > 0 && state.zoom === ZOOMS[ZOOMS.length - 1];
    button.addEventListener('click', () => zoom(step));
  }
  pan($('detail').querySelector('.zoom-box'), keep);
}

/** One step in or out, or back to fit; around the middle of what is seen. */
function zoom(step, x, y) {
  const before = state.zoom;
  const i = ZOOMS.indexOf(before);
  state.zoom = step === 0 ? 1 : ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, i + step))];
  if (state.zoom === before) {
    return;
  }
  const box = $('detail').querySelector('.zoom-box');
  const factor = state.zoom / before;
  const px = x === undefined ? box.clientWidth / 2 : x;
  const py = y === undefined ? box.clientHeight / 2 : y;
  const left = (box.scrollLeft + px) * factor - px;
  const top = (box.scrollTop + py) * factor - py;
  detail();
  const after = $('detail').querySelector('.zoom-box');
  after.scrollLeft = left;
  after.scrollTop = top;
}

/** Wheel with ⌘ or Ctrl zooms where the pointer is; dragging moves the glyph. */
function pan(box, keep) {
  if (keep) {
    box.scrollLeft = keep[0];
    box.scrollTop = keep[1];
  }
  box.addEventListener('wheel', (event) => {
    if (event.ctrlKey || event.metaKey) {
      event.preventDefault();
      const r = box.getBoundingClientRect();
      zoom(event.deltaY < 0 ? 1 : -1, event.clientX - r.left, event.clientY - r.top);
    }
  }, {passive: false});
  let from = null;
  box.addEventListener('pointerdown', (event) => {
    from = [event.clientX, event.clientY, box.scrollLeft, box.scrollTop];
    box.setPointerCapture(event.pointerId);
  });
  box.addEventListener('pointermove', (event) => {
    if (from) {
      box.scrollLeft = from[2] - (event.clientX - from[0]);
      box.scrollTop = from[3] - (event.clientY - from[1]);
    }
  });
  box.addEventListener('pointerup', () => {
    from = null;
  });
}

function text() {
  try {
    const result = JSON.parse(state.demo.text($('text-input').value, Number($('text-size').value), $('text-language').value,
      $('text-features').value, $('text-vertical').checked));
    const input = $('text-input').value;
    const starts = [...new Set(result.glyphs.map((g) => g[1]))].sort((a, b) => a - b);
    const characters = (cluster) => {
      const end = starts.find((s) => s > cluster);
      return input.slice(cluster, end === undefined ? input.length : end);
    };
    $('text-drawing').innerHTML = result.svg;
    $('text-glyphs').innerHTML = '<tr><th>Glyph</th><th>Characters</th><th>From</th><th>Advance</th><th>dx</th><th>dy</th></tr>'
      + result.glyphs.map(([glyph, cluster, advance, dx, dy]) => `<tr><td>${glyph}</td><td>${escape(characters(cluster))}</td>`
        + `<td>${cluster}</td><td>${advance}</td><td>${dx}</td><td>${dy}</td></tr>`).join('');
  } catch (e) {
    $('text-drawing').textContent = fe.message(e);
  }
}

function tabs() {
  for (const tab of document.querySelectorAll('[role=tab]')) {
    tab.addEventListener('click', () => {
      state.tab = tab.getAttribute('aria-controls');
      for (const other of document.querySelectorAll('[role=tab]')) {
        const on = other === tab;
        other.setAttribute('aria-selected', String(on));
        $(other.getAttribute('aria-controls')).hidden = !on;
      }
      render();
    });
  }
}

function controls() {
  for (const id of ['metrics-text', 'metrics-size', 'text-input', 'text-size', 'text-features']) {
    $(id).addEventListener('input', () => later(render));
  }
  for (const id of ['text-language', 'text-vertical']) {
    $(id).addEventListener('change', render);
  }
  const set = $('glyph-set');
  set.innerHTML = SETS.map((s, i) => `<option value="${i}">${s.name}</option>`).join('');
  set.addEventListener('change', () => {
    state.set = Number(set.value);
    state.page = 0;
    render();
  });
  $('prev').addEventListener('click', () => {
    state.page--;
    render();
  });
  $('next').addEventListener('click', () => {
    state.page++;
    render();
  });
}

tabs();
controls();
cards();
})();
