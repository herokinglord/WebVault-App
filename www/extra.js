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
});
