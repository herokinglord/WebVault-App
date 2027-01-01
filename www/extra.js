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
    row(['⬇ التنزيلات', showDownloads]);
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
  let folder = '';
  css.textContent += '.grid button.site{background:none;padding:4px 0;display:flex;flex-direction:column;align-items:center;gap:6px}.dot{width:64px;height:64px;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#fff;font-size:26px;font-weight:700}.label{font-size:14px;line-height:1.3;width:100%;overflow-wrap:anywhere}header input,.card>input{width:100%}.card>input,.card>.grid{margin-bottom:8px}';

  // لون ثابت لكل موقع حسب اسمه
  const color = name => 'hsl(' + [...name].reduce((n, c) => (n * 31 + c.charCodeAt(0)) % 360, 0) + ' 55% 38%)';

  function editSite(f) {
    panel();
    $('page').append(f.name);
    row(['تغيير الاسم', () => { const n = prompt('الاسم', f.name); if (n) f.name = n; save(); show(); }]);
    (S.folders || []).filter(x => x !== f.folder).forEach(x => row(['نقل إلى: ' + x, () => { f.folder = x; save(); show(); }]));
    if (f.folder) row(['إخراج من المجلد', () => { f.folder = ''; save(); show(); }]);
    row(['حذف', () => { if (!confirm('حذف الموقع؟')) return; S.favs.splice(S.favs.indexOf(f), 1); save(); show(); }]);
    row(['العودة', show]);
  }

  function drawFavs() {
    const card = make($('page'), 'div', '', 'card fav-card');
    const grid = make(card, 'div', '', 'fav-grid');
    let editing = false;

    const fill = () => {
      grid.textContent = '';
      if (folder) {
        const back = make(grid, 'button', '← رجوع', 'fav-tile fav-back');
        back.onclick = () => { folder = ''; show(); };
      }
      if (!folder) (S.folders || []).forEach(name => {
        const item = make(grid, 'div', '', 'fav-tile fav-folder');
        const openFolder = make(item, 'button', '', 'fav-main');
        make(openFolder, 'span', '📁', 'fav-icon');
        make(openFolder, 'span', name, 'fav-label').dir = 'auto';
        openFolder.onclick = () => { folder = name; show(); };
        const more = make(item, 'button', '⋮', 'fav-more');
        more.onclick = () => {
          if (!confirm('حذف المجلد؟ المواقع الموجودة بداخله ستظل محفوظة.')) return;
          S.favs.forEach(f => { if (f.folder === name) f.folder = ''; });
          S.folders = (S.folders || []).filter(x => x !== name); save(); show();
        };
      });

      const add = make(grid, 'button', '', 'fav-tile fav-add');
      make(add, 'span', '+', 'fav-add-icon');
      make(add, 'span', 'إضافة موقع', 'fav-label');
      add.onclick = () => {
        let u = (prompt('رابط الموقع') || '').trim();
        if (!u) return;
        if (!/^https?:\/\//i.test(u)) u = 'https://' + u;
        const name = (prompt('اكتب اسم للموقع') || '').trim();
        if (name) { S.favs.push({name, url:u, folder}); save(); show(); }
      };

      S.favs.filter(f => (f.folder || '') === folder).forEach(f => {
        const item = make(grid, 'div', '', 'fav-tile fav-site');
        const main = make(item, 'button', '', 'fav-main');
        make(main, 'span', [...f.name][0].toUpperCase(), 'fav-icon').style.background = color(f.name);
        make(main, 'span', f.name, 'fav-label').dir = 'auto';
        main.onclick = () => open(f.url);
        const more = make(item, 'button', '⋮', 'fav-more');
        more.onclick = () => editSite(f);
      });

      if (!folder) {
        const addFolder = make(grid, 'button', '', 'fav-tile fav-folder-add');
        make(addFolder, 'span', '📁+', 'fav-icon');
        make(addFolder, 'span', 'مجلد جديد', 'fav-label');
        addFolder.onclick = () => {
          const name = (prompt('اسم المجلد') || '').trim();
          if (name && !(S.folders || []).includes(name)) { S.folders = [...(S.folders || []), name]; save(); show(); }
        };
      }
    };

    const tip = make(card, 'div', '', 'fav-tip');
    make(tip, 'span', '💡');
    make(tip, 'span', 'اضغط على ⋮ لإدارة الموقع أو المجلد');
    fill();
  }

  home = () => {
    const stats = make($('page'), 'div', '', 'card');
    make(stats, 'div', (S.total || 0).toLocaleString('en-GB'), 'big');
    make(stats, 'div', 'إعلان وأداة تتبع محجوبة');
    [['الحماية', S.on ? 'مفعلة ✓' : 'متوقفة'],
     ['قواعد الحجب', rules.toLocaleString('en-GB')],
     ['آخر تحديث', S.updated ? new Date(S.updated).toLocaleDateString('en-GB') : 'لم يتم']
    ].forEach(([name, value]) => {
      const line = make(stats, 'div', '', 'line');
      make(line, 'span', name); make(line, 'span', value);
    });

    drawFavs();

    const tools = make($('page'), 'div', '', 'card');
    make(tools, 'h3', 'أدوات المتصفح');
    const g = make(tools, 'div', '', 'grid');
    tile(g, '⬇\nالتنزيلات', showDownloads);
    tile(g, '🛡\nفحص موقع', checkSite);
    tile(g, '🕘\nالسجل', showHistory);
    tile(g, '🗂\nالتبويبات', () => actions.tabs());
    tile(g, '⚙️ الإعدادات', () => actions.menu());
    tile(g, 'ℹ️\nحول التطبيق', about);
  };
  // زر ★: خانة الاسم فاضية لكتابة أي اسم
  $('fav').onclick = () => {
    const u = tab().url;
    if (!u) return alert('افتح صفحة الأول');
    if (S.favs.some(f => f.url === u)) return alert('الصفحة محفوظة قبل كده');
    const name = prompt('اكتب اسم للصفحة (سيبه فاضي لاستخدام اسم الموقع)');
    if (name === null) return;
    S.favs.push({name: name.trim() || host(u), url: u});
    save(); alert('تم الحفظ');
  };
  if (!tab().url) show();

  // مدير التنزيلات
  function showDownloads() {
    panel();
    row(['العودة', show]);
    row(['+ تنزيل من رابط', () => {
      const u = (prompt('رابط الملف') || '').trim();
      if (/^https?:\/\//i.test(u)) call('dlstart', u);
    }]);
    const filters = make($('page'), 'div', '', 'grid');
    filters.style.marginBottom = '12px';
    const list = make($('page'), 'div');
    const isVideo = n => /\.(mp4|mkv|webm|m4v|mov|ts)$/i.test(n), isAudio = n => /\.(mp3|m4a|wav|ogg|aac)$/i.test(n);
    const kinds = {
      'الكل': () => true,
      'الفيديوهات': d => isVideo(d.name),
      'الصوتيات': d => isAudio(d.name),
      'الملفات': d => !isVideo(d.name) && !isAudio(d.name),
      'قيد التحميل': d => d.status !== 8 && d.status !== 16,
      'المكتملة': d => d.status === 8
    };
    let kind = 'الكل';
    Object.keys(kinds).forEach(name => {
      const b = make(filters, 'button', name);
      b.onclick = () => { kind = name; mark(); render(); };
    });
    const mark = () => [...filters.children].forEach(b => b.textContent = (b.textContent.replace('✓ ', '') === kind ? '✓ ' : '') + b.textContent.replace('✓ ', ''));
    mark();
    const mb = n => (n / 1048576).toFixed(1) + ' MB';
    const icon = n => /\.(mp4|mkv|webm|ts)$/i.test(n) ? '🎬' : /\.(mp3|m4a|wav)$/i.test(n) ? '🎵' : /\.(jpe?g|png|gif|webp)$/i.test(n) ? '🖼' : /\.apk$/i.test(n) ? '📦' : '📄';
    let before = '', all = [];
    const render = () => {
        const items = all.filter(kinds[kind]);
        list.textContent = items.length ? '' : 'لا توجد تنزيلات.';
        items.forEach(d => {
          const card = make(list, 'div', '', 'card');
          make(card, 'div', icon(d.name) + ' ' + d.name).style.wordBreak = 'break-all';
          const state = {1:'في الانتظار', 2:'جاري التنزيل', 4:'متوقف مؤقتاً', 8:'اكتمل ✓', 16:'فشل ✗'}[d.status] || '';
          make(card, 'small', state + ' — ' + mb(d.done) + (d.size > 0 ? ' من ' + mb(d.size) : ''));
          if (d.status === 16) {
            const why = d.reason === 404 ? 'الرابط غير موجود (404)' : d.reason === 403 ? 'الموقع رفض التنزيل (403)'
              : d.reason === 1006 ? 'مفيش مساحة كافية' : d.reason === 1005 ? 'تحويلات كتير' : d.reason === 1004 ? 'انقطع الاتصال'
              : 'كود الخطأ ' + d.reason;
            make(card, 'div', 'السبب: ' + why);
          }
          if (d.status !== 8 && d.size > 0) {
            const bar = make(card, 'progress');
            bar.max = d.size; bar.value = d.done; bar.style.width = '100%';
          }
          const g = make(card, 'div', '', 'grid');
          if (d.status === 8) tile(g, /\.apk$/i.test(d.name) ? '📲 تثبيت' : 'فتح', () => call('dlopen', d.id).catch(() => alert('لا يمكن فتح الملف من هنا، افتحه من «ملفاتي»')));
          if (d.status === 1 || d.status === 2) tile(g, '⏸ إيقاف', () => call('dlpause', d.id));
          if (d.status === 4) tile(g, '▶ استئناف', () => call('dlresume', d.id));
          if (d.status === 16) tile(g, 'إعادة', () => call('dlresume', d.id));
          tile(g, d.status === 8 || d.status === 16 ? 'حذف' : 'إلغاء', () => {
            if (confirm('حذف الملف؟')) call('dlremove', d.id);
          });
        });
    };
    const draw = async () => {
      if (!list.isConnected) return;
      all = (await call('downloads')).sort((a, b) => b.id - a.id);
      const now = JSON.stringify(all);
      if (now !== before && list.isConnected) {
        before = now;
        render();
      }
      setTimeout(draw, 1000);
    };
    draw();
  }

  // خلفية من صور الموبايل
  const setBg = () => {
    let img = null;
    try { img = localStorage.wvBg; } catch (e) {}
    $('page').style.background = img ? 'linear-gradient(#0007,#0007), url(' + img + ') center/cover' : '';
  };
  const picker = document.createElement('input');
  picker.type = 'file'; picker.accept = 'image/*'; picker.hidden = true;
  document.body.append(picker);
  picker.onchange = () => {
    const file = picker.files[0];
    if (!file) return;
    const photo = new Image();
    photo.onload = () => {
      const k = Math.min(1, 1280 / Math.max(photo.width, photo.height));
      const c = document.createElement('canvas');
      c.width = photo.width * k; c.height = photo.height * k;
      c.getContext('2d').drawImage(photo, 0, 0, c.width, c.height);
      try { localStorage.wvBg = c.toDataURL('image/jpeg', 0.8); setBg(); show(); }
      catch (e) { alert('الصورة كبيرة، اختار صورة تانية'); }
      URL.revokeObjectURL(photo.src);
    };
    photo.src = URL.createObjectURL(file);
    picker.value = '';
  };
  const menuBeforeBg = actions.menu;
  actions.menu = () => {
    menuBeforeBg();
    row(['🖼 اختيار خلفية', () => picker.click()]);
    row(['إزالة الخلفية', () => { localStorage.removeItem('wvBg'); setBg(); show(); }]);
  };
  setBg();

  // المظهر الجديد: تركواز مجسم
  const theme = make(document.head, 'style');
  theme.textContent = `
  :root{--bg:#06141a;--card:#0f252d;--ink:#eafcff;--on:#0fbf8f;color-scheme:dark}
  body{background:radial-gradient(circle at 80% 20%,#0d4b55,#030a0d 60%)}
  header,nav{background:#0a1d24;border:1px solid #1d5661;box-shadow:0 0 12px #00e5ff33}
  header{border-radius:0 0 18px 18px}
  nav{border-radius:18px 18px 0 0}
  header button,header input,nav button{background:linear-gradient(#173540,#0a1a20);box-shadow:inset 0 1px #ffffff22}
  .card{background:linear-gradient(145deg,#12303a,#08171d);border:1px solid #1fd6e655;border-radius:22px;box-shadow:0 6px 16px #0009,inset 0 0 18px #00e5ff14}
  .grid button{white-space:pre-line;line-height:1.7}
  .grid button:not(.site),.card>button{background:linear-gradient(#1a3b46,#0b1d24);border:1px solid #2b6672;border-radius:16px;box-shadow:0 4px 0 #04090c}
  .dot{box-shadow:0 0 0 4px #19e6d044,0 6px 12px #000a,inset 0 3px 6px #fff5,inset 0 -5px 8px #0007}
  button{transition:transform .1s,filter .1s}
  button:active{transform:translateY(3px) scale(.97);filter:brightness(1.5)}
  nav button{display:flex;flex-direction:column;align-items:center;justify-content:center;line-height:1.1}
  nav button::after{font-size:10px;color:#8fdfe8}
  [data-do=back]::after{content:'رجوع'}[data-do=forward]::after{content:'التالي'}
  [data-do=reload]::after{content:'تحديث'}[data-do=home]::after{content:'الرئيسية'}
  [data-do=menu]::after{content:'القائمة'}
  .brand{text-align:center;margin-bottom:12px;font-size:30px;font-weight:700;text-shadow:0 0 14px #00e5ff}
  .brand .dev{font-size:22px;font-weight:900;margin-top:6px;color:#fff;text-shadow:0 1px 0 #19e6d0,0 2px 0 #0fb5b0,0 3px 0 #087a85,0 4px 0 #044653,0 6px 12px #00e5ff66}
  .brand small{display:block;font-size:13px;font-weight:400;text-shadow:none}`;
  const dash = home;
  home = () => {
    const brand = make($('page'), 'div', '🛡 WebVault', 'brand');
    brand.dir = 'ltr';
    make(brand, 'small', 'تصفح آمن وخفيف').dir = 'rtl';
    dash();
  };
  if (!tab().url) show();

  // محركات البحث
  const searchers = {
    'DuckDuckGo':'https://duckduckgo.com/?q=',
    'Google':'https://www.google.com/search?q=',
    'Bing':'https://www.bing.com/search?q=',
    'Brave Search':'https://search.brave.com/search?q=',
    'Yandex':'https://yandex.com/search/?text=',
    'Mojeek':'https://www.mojeek.com/search?q=',
    'Kagi':'https://kagi.com/search?q=',
    'Startpage':'https://www.startpage.com/sp/search?query=',
    'Perplexity':'https://www.perplexity.ai/search?q=',
    'Yahoo':'https://search.yahoo.com/search?p='
  };
  const engine = () => searchers[S.engine] ? S.engine : 'DuckDuckGo';
  open = input => {
    const v = input.trim();
    if (!v) return;
    const url = /^https?:\/\//i.test(v) ? v : /^\S+\.\S+$/.test(v) ? 'https://' + v : searchers[engine()] + encodeURIComponent(v);
    const existed = tab().url;
    tab().url = url; show();
    if (existed) call('load', url);
  };
  function chooseEngine() {
    panel();
    row(['العودة', show]);
    Object.keys(searchers).forEach(name => row([(name === engine() ? '✓ ' : '') + name, () => { S.engine = name; save(); chooseEngine(); }]));
  }
  const menuBeforeEngines = actions.menu;
  actions.menu = () => {
    menuBeforeEngines();
    [...$('page').querySelectorAll('button')].filter(b => b.textContent.startsWith('محرك البحث')).forEach(b => b.parentElement.remove());
    row(['🔍 محرك البحث: ' + engine(), chooseEngine]);
  };

  // اختيار محرك البحث داخل شريط البحث
  theme.textContent += '#engine{position:relative;min-width:38px;min-height:44px;display:flex;align-items:center;justify-content:center;border-radius:10px;border:1px solid #2b6672;background:#12303a;font-weight:700}#engine select{position:absolute;inset:0;width:100%;opacity:0}';
  const box = document.createElement('span');
  box.id = 'engine';
  const letter = make(box, 'span');
  const select = make(box, 'select');
  Object.keys(searchers).forEach(name => make(select, 'option', name).value = name);
  $('address').before(box);
  select.onchange = () => {
    S.engine = select.value; save(); sync();
    const text = $('address').value.trim();
    if (text && text !== tab().url) open(text);
  };
  function sync() {
    select.value = engine();
    letter.textContent = engine()[0] + '▾';
    // تحديث عدد قواعد الحجب في اللوحة بعد تحميلها
    document.querySelectorAll('.line').forEach(l => {
      if (l.firstChild.textContent === 'قواعد الحجب') l.lastChild.textContent = rules.toLocaleString('en-GB');
    });
  }
  sync();
  setInterval(sync, 1500);

  // الزر داخل مربع البحث
  theme.textContent += '#searchbox{position:relative;flex:1;min-width:0;display:flex}#searchbox #address{width:100%;padding-right:46px}#searchbox #engine{position:absolute;right:3px;top:3px;bottom:3px;min-height:0;min-width:40px}';
  const searchbox = document.createElement('span');
  searchbox.id = 'searchbox';
  $('address').before(searchbox);
  searchbox.append($('address'), box);
  $('address').placeholder = 'ابحث…';

  // فحص المواقع
  function checkSite() {
    let u = tab().url || (prompt('اكتب رابط الموقع') || '').trim();
    if (!u) return;
    if (!/^https?:\/\//i.test(u)) u = 'https://' + u;
    const h = host(u);
    if (!h) return alert('الرابط غير صحيح');
    const warnings = risks(u);
    panel();
    row(['العودة', show]);
    const card = make($('page'), 'div', '', 'card');
    make(card, 'h3', h).dir = 'ltr';
    if (!warnings.length) make(card, 'div', 'مفيش علامات خطر واضحة، لكن ده مش ضمان إنه آمن.');
    warnings.forEach(w => make(card, 'div', '⚠️ ' + w));
    row(['فحص في VirusTotal', () => open('https://www.virustotal.com/gui/domain/' + h)]);
    row(['فحص Google للتصفح الآمن', () => open('https://transparencyreport.google.com/safe-browsing/search?url=' + encodeURIComponent(h))]);
  }
  const menuBeforeCheck = actions.menu;
  actions.menu = () => {
    menuBeforeCheck();
    row(['🛡 فحص الموقع', checkSite]);
  };

  // الفحص التلقائي
  function risks(u) {
    const h = host(u), list = [];
    if (/^http:/i.test(u)) list.push('الاتصال غير مشفر (http)');
    if (/^\d+(\.\d+){3}$/.test(h)) list.push('العنوان رقم IP بدل اسم موقع');
    if (h.includes('xn--')) list.push('الاسم فيه حروف ممكن تقلد موقع معروف');
    if (/1xbet|melbet|linebet|mostbet|casino/i.test(h)) list.push('موقع مراهنات');
    if (h.split('.').length > 4) list.push('اسم فيه أجزاء كتير بشكل مريب');
    return list;
  }
  const checked = new Set();
  setInterval(() => {
    const u = tab().url, h = host(u);
    if (!h) return;
    const found = risks(u), key = h + found.join();
    if (!found.length || checked.has(key)) return;
    checked.add(key);
    if (confirm('⚠️ تحذير: ' + h + '\n' + found.join('\n') + '\n\nترجع للصفحة السابقة؟')) call('back');
  }, 1000);

  // مزيد من المميزات
  theme.textContent += '[data-do=home]{background:radial-gradient(circle at top,#0f7d86,#0a1a20 75%);border:1px solid #19e6d0;border-radius:18px 18px 10px 10px}';

  const needPage = () => {
    if (tab().url) return tab().url;
    alert('افتح صفحة الأول');
  };
  const translate = () => {
    const u = needPage();
    if (u) open('https://translate.google.com/translate?sl=auto&tl=ar&u=' + encodeURIComponent(u));
  };
  const summarize = () => {
    const u = needPage();
    if (u) open('https://www.perplexity.ai/search?q=' + encodeURIComponent('لخص هذه الصفحة بالعربي: ' + u));
  };
  const clean = async () => {
    if (!confirm('مسح الكوكيز والذاكرة المؤقتة والسجل؟')) return;
    await call('clear');
    hist = []; store();
    alert('تم التنظيف');
  };
  const speed = async () => {
    S.noImg = !S.noImg; save();
    await call('images', S.noImg);
    alert(S.noImg ? 'وضع السرعة شغال: الصور متوقفة' : 'وضع السرعة متوقف: الصور رجعت');
  };
  function privacy() {
    const h = host(tab().url);
    panel();
    row(['العودة', show]);
    row([S.on ? 'منع التتبع والإعلانات: شغال ✓' : 'منع التتبع والإعلانات: متوقف', () => { S.on = !S.on; save(); protect(); shield(); privacy(); }]);
    if (h) row([(S.off.includes(h) ? 'تفعيل' : 'إيقاف') + ' الحماية لموقع ' + h, () => {
      S.off = S.off.includes(h) ? S.off.filter(x => x !== h) : [...S.off, h]; save(); protect(); privacy(); }]);
    row(['مسح الكوكيز والسجل', clean]);
  }

  const homeBeforeMore = home;
  home = () => {
    homeBeforeMore();
    const card = make($('page'), 'div', '', 'card');
    make(card, 'h3', '✨ مزيد من المميزات');
    const g = make(card, 'div', '', 'grid');
    tile(g, '⚡\nوضع السرعة', speed);
    tile(g, '🔒\nالخصوصية', privacy);
    tile(g, '🌐\nترجمة الصفحة', translate);
    tile(g, '🤖\nتلخيص AI', summarize);
    tile(g, '🧹\nتنظيف البيانات', clean);
    tile(g, '🔍\nمحرك البحث', chooseEngine);
  };
  const menuBeforeMore = actions.menu;
  actions.menu = () => {
    menuBeforeMore();
    row(['🌐 ترجمة الصفحة', translate]);
    row(['🤖 تلخيص الصفحة بالذكاء الاصطناعي', summarize]);
    row(['🔒 مركز الخصوصية', privacy]);
  };
  if (!tab().url) show();

  // أيقونة التنزيل: تظهر أثناء التنزيل أو عند اكتمال ملف جديد
  const dlButton = document.createElement('button');
  dlButton.hidden = true;
  dlButton.style.cssText = 'padding:0 8px;font-weight:700';
  $('ai').before(dlButton);
  let pending = new Set(), finished = 0;
  dlButton.onclick = () => { finished = 0; dlButton.hidden = !pending.size; showDownloads(); };
  setInterval(async () => {
    const items = await call('downloads');
    finished += items.filter(d => d.status === 8 && pending.has(d.id)).length;
    pending = new Set(items.filter(d => d.status === 1 || d.status === 2).map(d => d.id));
    dlButton.hidden = !pending.size && !finished;
    dlButton.textContent = pending.size ? '⬇ ' + pending.size : '✅⬇';
  }, 1000);

  // زر التنزيلات في شريط التنقل
  const dlTab = document.createElement('button');
  dlTab.textContent = '⬇';
  dlTab.dataset.tab = 'downloads';
  dlTab.onclick = e => { e.stopPropagation(); showDownloads(); };
  document.querySelector('nav').insertBefore(dlTab, document.querySelector('nav [data-do=menu]'));
  theme.textContent += "nav button[data-tab=downloads]::after{content:'التنزيلات'}";

  // تعديلات مراجعة الواجهة
  function about() {
    panel();
    row(['العودة', show]);
    const card = make($('page'), 'div', '', 'card');
    make(card, 'h3', 'WebVault');
    make(card, 'div', 'المطور محمد جمال', 'dev');
  }
  const shieldBase = shield;
  shield = () => {
    shieldBase();
    if (!tab().url && S.on) $('shield').textContent = 'محمي ' + (S.total || 0);
  };
  setInterval(shield, 1500);
  theme.textContent += 'header,nav{box-shadow:none}.card{box-shadow:0 4px 10px #0007}.dot{width:54px;height:54px;font-size:22px;box-shadow:0 4px 8px #000a}.brand{text-shadow:0 0 6px #00e5ff88}header button,#engine{min-width:44px}input::placeholder{color:#b9d6dc}.dev{font-size:18px;font-weight:700}';

  // واجهة المفضلة والشريط الجانبي: تصميم موحد وهادئ مع الإبقاء على الوظائف الحالية
  theme.textContent += `
  .fav-card{padding:12px;background:linear-gradient(145deg,#0d4650,#092a32);border:1px solid #20cbd0;border-radius:24px}
  .fav-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px;direction:rtl}
  .fav-tile{position:relative;min-width:0;min-height:112px;border:1px solid #20b9c4;border-radius:20px;background:linear-gradient(150deg,#14515b,#092b34);box-shadow:inset 0 1px 8px #7fffff18,0 5px 10px #00151b66;overflow:hidden;color:#efffff}
  .fav-main{width:100%;height:100%;min-height:110px;border:0;background:transparent;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:8px;padding:12px 8px 10px;color:inherit}
  .fav-icon{width:54px;height:54px;border-radius:16px;display:flex;align-items:center;justify-content:center;color:#fff;font-size:27px;font-weight:800;background:linear-gradient(145deg,#0daeb8,#07505b);box-shadow:0 3px 8px #00151b66}
  .fav-label{font-size:14px;line-height:1.25;font-weight:700;text-align:center;max-width:100%;overflow-wrap:anywhere}
  .fav-more{position:absolute;top:4px;right:5px;width:28px;min-width:28px;height:30px;padding:0;border:0;background:#0a303888;color:#d9ffff;font-size:23px;line-height:1;border-radius:9px}
  .fav-add{display:flex;flex-direction:column;align-items:center;justify-content:center;gap:8px;background:linear-gradient(145deg,#087d83,#0b3a45)}
  .fav-add-icon{width:58px;height:58px;border-radius:50%;display:flex;align-items:center;justify-content:center;background:linear-gradient(145deg,#14d9dc,#087b88);font-size:42px;line-height:1;color:white;box-shadow:0 3px 10px #00151b66}
  .fav-folder-add{display:flex;flex-direction:column;align-items:center;justify-content:center;gap:8px}
  .fav-back{font-weight:700}
  .fav-tip{margin-top:14px;padding:13px 12px;border:1px solid #178c98;border-radius:16px;background:#0b3944;color:#bce8ed;text-align:center;font-size:13px;display:flex;align-items:center;justify-content:center;gap:9px}
  #searchbox{border:1px solid #20cbd0;border-radius:18px;background:linear-gradient(145deg,#10434d,#08252e);box-shadow:0 4px 12px #00151b55;padding:3px;min-height:48px;align-items:center}
  #searchbox #address{background:transparent;border:0;box-shadow:none;color:#efffff;min-height:44px;padding-left:12px;padding-right:48px}
  #searchbox #engine{border-radius:12px;background:#0e5660;border-color:#28bfc6}
  /* قائمة جانبية أصغر وأزرارها موحدة */
  #page button{font-family:inherit}
  #page .fav-card h3{display:none}
  @media(max-width:390px){.fav-grid{gap:7px}.fav-tile{min-height:98px;border-radius:16px}.fav-main{min-height:96px;padding:8px 5px}.fav-icon{width:46px;height:46px;font-size:23px}.fav-label{font-size:12px}}
  `;

  const headerSearchParent = searchbox.parentNode;
  const headerSearchNext = searchbox.nextSibling;
  const showWithSingleSearch = show;
  show = () => {
    showWithSingleSearch();
    if (!tab().url) {
      const statsCard = $('page').querySelector('.card');
      if (statsCard) statsCard.after(searchbox);
    } else if (headerSearchParent) {
      if (headerSearchNext && headerSearchNext.parentNode === headerSearchParent) headerSearchParent.insertBefore(searchbox, headerSearchNext);
      else headerSearchParent.append(searchbox);
    }
  };

  shield();
});
