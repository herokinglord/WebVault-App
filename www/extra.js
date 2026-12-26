// إضافات WebVault: أيقونات، توفير البيانات، سجل التصفح
document.addEventListener('deviceready', () => {
  const css = document.createElement('style');
  css.textContent = 'nav{gap:3px;padding:4px}nav button{flex:1;min-width:0;padding:0;font-size:22px}#count{font-size:11px}header button{padding:0 9px}';
  document.head.append(css);
  const icons = {back:'→', forward:'←', reload:'⟳', home:'⌂', menu:'☰'};
  for (const k in icons) document.querySelector('[data-do="' + k + '"]').textContent = icons[k];

  if (S.noImg) call('images', true);

  let hist = [];
  try { hist = JSON.parse(localStorage.wvHist || '[]'); } catch (e) {}
  const store = () => localStorage.wvHist = JSON.stringify(hist);
  setInterval(() => {
    const u = tab().url;
    if (!u || (hist[0] && hist[0].url === u)) return;
    hist = [{url:u, time:Date.now()}, ...hist.filter(x => x.url !== u)].slice(0, 100);
    store();
  }, 2000);

  function showHistory() {
    panel();
    row(['العودة', show]);
    row(['مسح السجل', () => { hist = []; store(); showHistory(); }]);
    hist.forEach(x => {
      let name = x.url;
      try { name = decodeURIComponent(x.url.replace(/^https?:\/\//, '')); } catch (e) {}
      row([name, () => open(x.url)]);
    });
  }

  const menu = actions.menu;
  actions.menu = () => {
    menu();
    row(['سجل التصفح', showHistory]);
    row([S.noImg ? 'تشغيل الصور' : 'توفير البيانات (إيقاف الصور)', async () => {
      S.noImg = !S.noImg; save();
      await call('images', S.noImg);
      show();
      if (tab().url) call('reload');
    }]);
  };

  // لوحة التحكم الرئيسية
  css.textContent += '.card{background:var(--card);border-radius:16px;padding:14px;margin-bottom:12px}.card h3{margin:0 0 10px}.big{font-size:40px;font-weight:700}.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}.grid button{background:var(--bg);min-width:0;min-height:72px;overflow:hidden}.line{display:flex;justify-content:space-between;padding:6px 0}';

  const seen = {};
  setInterval(() => {
    const t = tab(), n = t.blocked || 0, old = seen[t.id] || 0;
    seen[t.id] = n;
    const add = n >= old ? n - old : n;
    if (!add) return;
    S.total = (S.total || 0) + add; save();
  }, 1000);

  const make = (parent, type, text, cls) => {
    const el = document.createElement(type);
    el.textContent = text || '';
    if (cls) el.className = cls;
    parent.append(el);
    return el;
  };
  const tile = (grid, text, fn) => make(grid, 'button', text).onclick = fn;
  const favList = home;

  home = () => {
    const stats = make($('page'), 'div', '', 'card');
    make(stats, 'div', (S.total || 0).toLocaleString('ar-EG'), 'big');
    make(stats, 'div', 'إعلان وأداة تتبع محجوبة');
    [['الحماية', S.on ? 'مفعلة ✓' : 'متوقفة'],
     ['قواعد الحجب', rules.toLocaleString('ar-EG')],
     ['آخر تحديث', S.updated ? new Date(S.updated).toLocaleDateString('ar-EG') : 'لم يتم']
    ].forEach(([name, value]) => {
      const line = make(stats, 'div', '', 'line');
      make(line, 'span', name); make(line, 'span', value);
    });

    const favs = make($('page'), 'div', '', 'card');
    make(favs, 'h3', 'مواقعك المفضلة');
    const grid = make(favs, 'div', '', 'grid');
    S.favs.forEach(f => tile(grid, '★ ' + f.name, () => open(f.url)));
    if (S.favs.length) tile(grid, '✎ تعديل', () => { panel(); row(['العودة', show]); favList(); });
    else make(favs, 'div', 'احفظ موقع من زر ★ فوق.');

    const tools = make($('page'), 'div', '', 'card');
    make(tools, 'h3', 'أدوات المتصفح');
    const g = make(tools, 'div', '', 'grid');
    tile(g, 'السجل', showHistory);
    tile(g, 'التبويبات', () => actions.tabs());
    tile(g, 'الإعدادات', () => actions.menu());
  };
  if (!tab().url) show();
});
