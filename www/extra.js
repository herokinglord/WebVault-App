document.addEventListener('deviceready', () => {
  S.favs = S.favs || []; S.folders = S.folders || []; S.off = S.off || []; S.total = S.total || 0;
  S.aiProvider = S.aiProvider || 'gemini';
  S.aiKeys = S.aiKeys || {};
  S.geminiModel = S.geminiModel || null;
  S.aiSearchMode = S.aiSearchMode || 'answer'; // 'answer' | 'research' | 'compare'

  const obsOn = () => S.obs !== false;
  const css = document.createElement('style');
  css.textContent = 'nav{gap:3px;padding:4px}nav button{flex:1;min-width:0;padding:0;font-size:22px}#count{font-size:11px}header button{padding:0 9px}';
  document.head.append(css);
  const icons = {back:'→', forward:'←', reload:'⟳', home:'⌂', menu:'☰'};
  for (const k in icons) { const el = document.querySelector('[data-do="' + k + '"]'); if (el) el.textContent = icons[k]; }
  ['back','forward','reload'].forEach(k => { const b = document.querySelector('[data-do="' + k + '"]'); if (b) b.remove(); });

  if (S.noImg) call('images', true);
  call('obs', obsOn());

  const tickTasks = []; let tickCount = 0;
  const every = (s, fn) => tickTasks.push({s, fn});
  setInterval(() => {
    if (document.hidden) return;
    tickCount++;
    for (const t of tickTasks) if (tickCount % t.s === 0) {
      try { const r = t.fn(); if (r && r.catch) r.catch(() => {}); } catch (e) {}
    }
  }, 1000);

  let hist = [];
  try { hist = JSON.parse(localStorage.wvHist || '[]'); } catch (e) {}
  const store = () => { try { localStorage.wvHist = JSON.stringify(hist); } catch (e) {} };
  every(2, () => {
    if (S.private) return;
    const u = tab().url;
    if (!u || (hist[0] && hist[0].url === u)) return;
    hist = [{url:u, time:Date.now()}, ...hist.filter(x => x.url !== u)].slice(0, 100);
    store();
  });

  const make = (p, tag, text, cls) => { const e = document.createElement(tag); e.textContent = text || ''; if (cls) e.className = cls; p.append(e); return e; };
  const tile = (g, text, fn) => make(g, 'button', text).onclick = fn;
  const mb = n => (n / 1048576).toFixed(1) + ' MB';

  function showHistory() {
    panel(); row(['العودة', show]);
    row(['مسح السجل', () => { hist = []; store(); showHistory(); }]);
    const card = make($('page'), 'div', '', 'card');
    const search = make(card, 'input'); search.placeholder = 'ابحث في السجل'; search.dir = 'auto';
    const list = make(card, 'div');
    const render = () => {
      list.textContent = '';
      const q = search.value.trim().toLowerCase();
      const items = hist.map((x, i) => ({x, i})).filter(({x}) => !q || x.url.toLowerCase().includes(q));
      if (!items.length) { make(list, 'div', 'لا توجد نتائج'); return; }
      items.forEach(({x, i}) => {
        const rowDiv = make(list, 'div'); rowDiv.style.cssText = 'display:flex;gap:6px;margin-bottom:6px';
        const b = make(rowDiv, 'button', '');
        b.style.cssText = 'flex:1;text-align:start;direction:auto;min-height:48px;border-radius:14px;border:1px solid #286574;background:linear-gradient(#173540,#0a1a20);color:#effcff;padding:8px 10px;overflow-wrap:anywhere';
        let name = x.url;
        if (x.url.startsWith('ai://')) name = '🤖 ' + x.url.slice(5);
        else try { name = decodeURIComponent(x.url.replace(/^https?:\/\//, '')); } catch (e) {}
        b.textContent = name;
        b.onclick = () => { if (x.url.startsWith('ai://')) aiSearch(x.url.slice(5)); else open(x.url); };
        const d = make(rowDiv, 'button', '✕');
        d.style.cssText = 'width:46px;min-height:48px;border-radius:14px;border:1px solid #5a2a2a;background:linear-gradient(#3a1a1a,#1a0a0a);color:#ffb4b4';
        d.onclick = () => { hist.splice(i, 1); store(); render(); };
      });
    };
    search.oninput = render; render();
  }

  const menu0 = actions.menu;
  actions.menu = () => {
    menu0();
    row(['⬇ التنزيلات', showDownloads]);
    row(['سجل التصفح', showHistory]);
    row([S.noImg ? 'تشغيل الصور' : 'توفير البيانات (إيقاف الصور)', async () => {
      S.noImg = !S.noImg; save(); await call('images', S.noImg); show(); if (tab().url) call('reload');
    }]);
  };

  css.textContent += '.card{background:var(--card);border-radius:16px;padding:14px;margin-bottom:12px}.card h3{margin:0 0 10px}.big{font-size:40px;font-weight:700}.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}.grid button{background:var(--bg);min-width:0;min-height:72px;overflow:hidden}.line{display:flex;justify-content:space-between;padding:6px 0}';
  const seen = {};
  every(1, () => {
    const t = tab(), n = t.blocked || 0, old = seen[t.id] || 0; seen[t.id] = n;
    const add = n >= old ? n - old : n; if (!add) return;
    S.total = (S.total || 0) + add; save();
  });

  let folder = '';
  document.addEventListener('click', e => { if (e.target.closest('[data-do=home]')) folder = ''; }, true);
  const iconCache = {};
  let unlocked = false;
  const locked = () => !!S.pin && !unlocked;
  const unlock = () => {
    if (!locked()) return true;
    if (prompt('الرقم السري') === S.pin) return (unlocked = true);
    alert('رقم غلط'); return false;
  };
  const setPin = () => {
    if (!unlock()) return;
    const p = prompt('رقم سري جديد (سيبه فاضي لإلغاء القفل)'); if (p === null) return;
    S.pin = p.trim(); unlocked = false; folder = ''; save(); show();
  };
  css.textContent += '.grid button.site{background:none;padding:4px 0;display:flex;flex-direction:column;align-items:center;gap:6px}.dot{width:64px;height:64px;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#fff;font-size:26px;font-weight:700;overflow:hidden}.label{font-size:14px;line-height:1.3;width:100%;overflow-wrap:anywhere}header input,.card>input{width:100%}.card>input,.card>.grid{margin-bottom:8px}';
  const color = name => 'hsl(' + [...name].reduce((n, c) => (n * 31 + c.charCodeAt(0)) % 360, 0) + ' 55% 38%)';
  const normUrl = u => { try { const x = new URL(u); return x.host.toLowerCase() + x.pathname.replace(/\/+$/, '') + x.search; } catch (e) { return u.trim().replace(/^https?:\/\//i, '').replace(/\/+$/, ''); } };

  function editSite(f) {
    panel();
    const card = make($('page'), 'div', '', 'card');
    make(card, 'h3', f.name).dir = 'auto';
    make(card, 'div', f.url).dir = 'ltr';
    row(['تغيير الاسم', () => { const n = prompt('الاسم', f.name); if (n) f.name = n; save(); show(); }]);
    (S.folders || []).filter(x => x !== f.folder).forEach(x => row(['نقل إلى: ' + x, () => { f.folder = x; save(); show(); }]));
    if (f.folder) row(['إخراج من المجلد', () => { f.folder = ''; save(); show(); }]);
    row(['حذف', () => { if (!confirm('حذف الموقع؟')) return; S.favs.splice(S.favs.indexOf(f), 1); save(); show(); }]);
    row(['العودة', show]);
  }

  function drawFavs() {
    const card = make($('page'), 'div', '', 'card');
    const title = make(card, 'h3', folder ? '📁 ' + folder + '  ←' : 'مواقعك المفضلة');
    if (folder) title.onclick = () => { folder = ''; show(); };
    const search = make(card, 'input'); search.placeholder = 'ابحث في المفضلة'; search.dir = 'auto';
    const grid = make(card, 'div', '', 'grid'); let editing = false;
    const fill = () => {
      grid.textContent = '';
      const q = search.value.trim().toLowerCase();
      if (!folder && !q) (S.folders || []).forEach(x => (b => { b.className = 'folder'; b.onclick = () => {
        if (x === '+18' && !unlock()) return;
        if (!editing) { folder = x; return show(); }
        if (!confirm('حذف المجلد؟ المواقع اللي فيه هتفضل')) return;
        S.favs.forEach(f => { if (f.folder === x) f.folder = ''; });
        S.folders = S.folders.filter(y => y !== x); save(); show();
      }; })(make(grid, 'button', '📁 ' + x)));
      S.favs.filter(f => !(locked() && f.folder === '+18')).filter(f => q ? (f.name + f.url).toLowerCase().includes(q) : (f.folder || '') === folder).forEach(f => {
        const b = make(grid, 'button', '', 'site');
        const dot = make(b, 'span', '', 'dot'); dot.style.background = color(f.name);
        const letter = editing ? '✎' : [...f.name][0].toUpperCase();
        if (editing) dot.textContent = letter;
        else {
          let origin = ''; try { origin = new URL(f.url).origin; } catch (e) {}
          dot.textContent = letter;
          if (origin) {
            const put = src => { const img = new Image(); img.onload = () => { dot.textContent = ''; img.style.cssText = 'width:100%;height:100%;object-fit:cover'; dot.append(img); }; img.src = src; };
            if (iconCache[origin]) put(iconCache[origin]);
            else call('flticon', origin).then(src => put(iconCache[origin] = src)).catch(() => {});
          }
        }
        make(b, 'span', f.name, 'label').dir = 'auto';
        b.onclick = () => editing ? editSite(f) : open(f.url);
      });
      if (q) return;
      if (!folder) tile(grid, '+ مجلد', () => {
        const n = (prompt('اسم المجلد') || '').trim();
        if (n && !(S.folders || []).includes(n)) { S.folders = [...(S.folders || []), n]; save(); show(); }
      });
    };
    search.oninput = fill;
    const edit = make(card, 'button', '✎ تعديل');
    edit.onclick = () => { editing = !editing; edit.textContent = editing ? 'تم' : '✎ تعديل'; fill(); };
    fill();
  }

  home = () => {
    const stats = make($('page'), 'div', '', 'card');
    make(stats, 'div', (S.total || 0).toLocaleString('en-GB'), 'big');
    make(stats, 'div', 'إعلان وأداة تتبع محجوبة');
    [['الحماية', S.on ? 'مفعلة ✓' : 'متوقفة'], ['قواعد الحجب', rules.toLocaleString('en-GB')], ['آخر تحديث', S.updated ? new Date(S.updated).toLocaleDateString('en-GB') : 'لم يتم']].forEach(([name, value]) => {
      const line = make(stats, 'div', '', 'line'); make(line, 'span', name); make(line, 'span', value);
    });
    drawFavs();
  };

  $('fav').onclick = () => {
    const u = tab().url; if (!u) return alert('افتح صفحة الأول');
    if (S.favs.some(f => normUrl(f.url) === normUrl(u))) return alert('الصفحة محفوظة قبل كده');
    const name = prompt('اكتب اسم للصفحة (سيبه فاضي لاستخدام اسم الموقع)');
    if (name === null) return;
    S.favs.push({name: name.trim() || host(u), url: u}); save(); alert('تم الحفظ');
  };

  const searchers = {'DuckDuckGo':'https://duckduckgo.com/?q=','Google':'https://www.google.com/search?q=','Bing':'https://www.bing.com/search?q=','Brave Search':'https://search.brave.com/search?q=','Yandex':'https://yandex.com/search/?text=','Mojeek':'https://www.mojeek.com/search?q=','Kagi':'https://kagi.com/search?q=','Startpage':'https://www.startpage.com/sp/search?query=','Perplexity':'https://www.perplexity.ai/search?q=','Yahoo':'https://search.yahoo.com/search?p='};
  const engineShort = {'DuckDuckGo':'DDG','Google':'Go','Bing':'Bi','Brave Search':'Br','Yandex':'Ya','Mojeek':'Mo','Kagi':'Ka','Startpage':'St','Perplexity':'Pe','Yahoo':'Yh'};
  const engine = () => (S.engine === 'AI' || searchers[S.engine]) ? S.engine : 'DuckDuckGo';

  open = input => {
    const v = input.trim(); if (!v) return;
    const eng = engine();
    if (eng === 'AI') {
      if (/^https?:\/\//i.test(v) || /^\S+\.\S+$/.test(v)) {
        const url = /^https?:\/\//i.test(v) ? v : 'https://' + v;
        const existed = tab().url;
        tab().url = url; show();
        if (existed) call('load', url);
        return;
      }
      aiSearch(v);
      return;
    }
    const url = /^https?:\/\//i.test(v) ? v : /^\S+\.\S+$/.test(v) ? 'https://' + v : searchers[eng] + encodeURIComponent(v);
    const existed = tab().url;
    tab().url = url; show();
    if (existed) call('load', url);
  };

  // ========== الذكاء الاصطناعي (إصلاحات الأخطاء والمصادقة وحالة البحث) ==========
  const apiProviders = {
    'gemini': { name: 'Gemini (مجاني)', help: 'aistudio.google.com/apikey' },
    'openai': {
      name: 'OpenAI',
      url: 'https://api.openai.com/v1/chat/completions',
      headers: k => ({'Authorization': 'Bearer ' + k, 'Content-Type': 'application/json'}),
      body: t => ({model: 'gpt-4o-mini', messages: [{role: 'user', content: t}]}),
      parse: r => (r && r.choices && r.choices[0] && r.choices[0].message && r.choices[0].message.content) || '',
      help: 'platform.openai.com/api-keys'
    },
    'groq': {
      name: 'Groq (مجاني)',
      url: 'https://api.groq.com/openai/v1/chat/completions',
      headers: k => ({'Authorization': 'Bearer ' + k, 'Content-Type': 'application/json'}),
      body: t => ({model: 'llama-3.3-70b-versatile', messages: [{role: 'user', content: t}]}),
      parse: r => (r && r.choices && r.choices[0] && r.choices[0].message && r.choices[0].message.content) || '',
      help: 'console.groq.com/keys'
    }
  };

  const aiCurrentProvider = () => (S.aiProvider && apiProviders[S.aiProvider]) ? S.aiProvider : 'gemini';
  const aiGetKey = p => ((S.aiKeys && S.aiKeys[p]) || '').trim();
  const isAqKey = k => /^AQ\./i.test(String(k || '').trim());
  const keySig = k => String(k || '').trim().slice(0, 8) + ':' + String(k || '').trim().length;

  const geminiAuthHeaders = key => {
    const k = String(key || '').trim();
    if (isAqKey(k)) return {'Authorization': 'Bearer ' + k, 'Content-Type': 'application/json'};
    return {'x-goog-api-key': k, 'Content-Type': 'application/json'};
  };

  const safeJsonParse = (s, fallback = null) => {
    if (typeof s !== 'string') return (s && typeof s === 'object') ? s : fallback;
    try { return JSON.parse(s); } catch (e) { return fallback; }
  };

  const copyTextAI = t => {
    const ta = document.createElement('textarea');
    ta.value = t; ta.style.cssText = 'position:fixed;opacity:0';
    document.body.append(ta); ta.select();
    try { document.execCommand('copy'); } catch (e) {}
    ta.remove();
  };

  const GEMINI_MODELS_URL = 'https://generativelanguage.googleapis.com/v1beta/models';
  let geminiModelsCache = null, geminiModelsAt = 0, geminiModelsKeySig = '';

  const aiPost = (payload, ms = 35000) => new Promise((resolve, reject) => {
    let settled = false;
    const timer = setTimeout(() => {
      if (!settled) { settled = true; reject('انتهت المهلة: السيرفر ماردش خلال ' + Math.round(ms / 1000) + ' ثانية'); }
    }, ms);
    call('aipost', payload).then(
      r => { if (!settled) { settled = true; clearTimeout(timer); resolve(r); } },
      e => { if (!settled) { settled = true; clearTimeout(timer); reject(e); } }
    );
  });

  async function geminiListModels(apiKey) {
    const sig = keySig(apiKey);
    if (geminiModelsCache && geminiModelsKeySig === sig && (Date.now() - geminiModelsAt < 3600e3)) {
      return geminiModelsCache;
    }
    const headers = geminiAuthHeaders(apiKey);
    const urls = isAqKey(apiKey)
      ? [GEMINI_MODELS_URL + '?pageSize=200', GEMINI_MODELS_URL + '?pageSize=200&key=' + encodeURIComponent(apiKey)]
      : [GEMINI_MODELS_URL + '?pageSize=200'];
    for (const u of urls) {
      try {
        const raw = await aiPost(JSON.stringify({ method: 'GET', url: u, headers }));
        const data = safeJsonParse(raw, null);
        if (!data || data.status >= 400) continue;
        const parsed = safeJsonParse(data.body, null);
        if (!parsed || !Array.isArray(parsed.models)) continue;
        const models = parsed.models
          .filter(m => (m.supportedGenerationMethods || []).includes('generateContent'))
          .map(m => String(m.name || '').replace(/^models\//, ''))
          .filter(Boolean);
        if (models.length) {
          geminiModelsCache = models; geminiModelsAt = Date.now(); geminiModelsKeySig = sig;
          return models;
        }
      } catch (e) {}
    }
    return null;
  }

  function rankGeminiModels(models) {
    if (!models || !models.length) return [];
    const rank = n => {
      let s = 0; const low = n.toLowerCase();
      if (/flash-lite/.test(low)) s += 95;
      else if (/flash/.test(low)) s += 100;
      else if (/pro/.test(low)) s += 60;
      if (/preview|exp|thinking|vision|audio|tts|image|embedding|gemma|aqa/.test(low)) s -= 60;
      const m = low.match(/(\d+)(?:\.(\d+))?/);
      if (m) s += parseFloat(m[0]) * 8;
      return s;
    };
    return [...models].sort((a, b) => rank(b) - rank(a));
  }
  function pickGeminiModel(models) {
    const list = rankGeminiModels(models);
    return list.length ? list[0] : null;
  }

  function buildSearchPrompt(query, mode) {
    const q = String(query || '').trim();
    if (mode === 'research') {
      return 'ابحث وأجب بتفصيل منظم باللغة العربية عن: ' + q + '\n\nقسّم الإجابة إلى:\n1. ملخص مباشر\n2. نقاط رئيسية\n3. تفاصيل أو اعتبارات مهمة\n4. 3 عبارات بحث مقترحة للتحقق من المصادر (في سطر أخير يبدأ بـ QUERIES: مفصولة بـ |).';
    }
    if (mode === 'compare') {
      return 'قارن وحلّل بوضوح باللغة العربية موضوع: ' + q + '\nاذكر الفروق الأساسية، المميزات والعيوب، وخلاصة عملية في النهاية.\nأضف في النهاية سطراً يبدأ بـ QUERIES: مع 3 عبارات بحث مفصولة بـ |.';
    }
    return 'أجب مباشرة وبوضوح واختصار مفيد باللغة العربية عن: ' + q + '\nأضف في النهاية سطراً يبدأ بـ QUERIES: مع 3 عبارات بحث قصيرة ومفيدة مفصولة بـ |.';
  }

  async function aiCall(prompt) {
    const p = aiCurrentProvider(), cfg = apiProviders[p], key = aiGetKey(p);
    if (!key) return { error: 'لم تُدخل مفتاح API لـ ' + cfg.name + ' — افتح ⚙️ الإعدادات' };

    if (p === 'gemini') {
      const headers = geminiAuthHeaders(key);
      const tryModel = async (m) => {
        const base = GEMINI_MODELS_URL + '/' + encodeURIComponent(m) + ':generateContent';
        const attempts = isAqKey(key)
          ? [
              { url: base, hdrs: headers },
              { url: base + '?key=' + encodeURIComponent(key), hdrs: {'Content-Type': 'application/json'} }
            ]
          : [{ url: base, hdrs: headers }];

        let lastRes = { busy: true, status: 0, msg: 'فشل الاتصال' };
        for (const att of attempts) {
          let raw;
          try {
            raw = await aiPost(JSON.stringify({
              url: att.url,
              headers: att.hdrs,
              body: JSON.stringify({ contents: [{ parts: [{ text: prompt }] }] })
            }));
          } catch (e) {
            lastRes = { busy: true, status: 0, msg: String(e) };
            continue;
          }
          const data = safeJsonParse(raw, null);
          if (!data) { lastRes = { error: 'رد غير صالح من الجسر (aipost)' }; continue; }
          const st = Number(data.status || 0);
          const bodyErr = safeJsonParse(data.body, null);
          const msg = (bodyErr && bodyErr.error && (bodyErr.error.message || bodyErr.error.status)) || String(data.body || '');

          if (st === 401 || st === 403) {
            lastRes = { authError: true, error: 'HTTP ' + st + ': ' + msg.slice(0, 300) };
            continue;
          }
          if (st === 404) return { retry: true, status: st, msg };
          if (st === 503 || st === 429 || st === 500) return { busy: true, status: st, msg };
          if (st >= 400 || st === 0) return { error: 'HTTP ' + st + ': ' + msg.slice(0, 300) };

          if (!bodyErr) return { error: 'رد غير صالح من Gemini (ليس JSON)' };
          if (bodyErr.promptFeedback && bodyErr.promptFeedback.blockReason) {
            return { error: 'تم حظر الطلب: ' + bodyErr.promptFeedback.blockReason };
          }
          const cand = bodyErr.candidates && bodyErr.candidates[0];
          const parts = (cand && cand.content && cand.content.parts) || [];
          const text = parts.map(x => x.text || '').join('').trim();
          if (!text) return { error: 'رد فارغ من Gemini' + (cand && cand.finishReason ? ' (' + cand.finishReason + ')' : '') };
          return { text };
        }
        return lastRes;
      };

      const models = await geminiListModels(key);
      const ranked = rankGeminiModels(models);
      const fallbackModels = ['gemini-2.5-flash', 'gemini-2.0-flash', 'gemini-1.5-flash'];
      const cands = [];
      if (S.geminiModel) cands.push(S.geminiModel);
      for (const m of ranked) if (!cands.includes(m)) cands.push(m);
      for (const m of fallbackModels) if (!cands.includes(m)) cands.push(m);
      const queue = cands.slice(0, 4);

      let lastErr = null;
      for (const m of queue) {
        const r = await tryModel(m);
        if (r.text) {
          if (S.geminiModel !== m) { S.geminiModel = m; save(); }
          return r;
        }
        if (r.authError && !isAqKey(key)) return { error: r.error };
        lastErr = r;
        await new Promise(res => setTimeout(res, 350));
      }
      if (lastErr && lastErr.error) return { error: lastErr.error };
      if (lastErr && lastErr.busy && !lastErr.status) return { error: 'فشل الاتصال: ' + lastErr.msg };
      if (lastErr && lastErr.busy) {
        return { error: 'الخدمة مزدحمة حالياً (HTTP ' + lastErr.status + ') على الموديلات المتاحة. أعد المحاولة بعد قليل.' };
      }
      return { error: 'تعذر الوصول إلى Gemini. تحقق من المفتاح أو افتح ⚙️ الإعدادات → 🔄 تحديث تلقائي.' };
    }

    try {
      const payload = JSON.stringify({ url: cfg.url, headers: cfg.headers(key), body: JSON.stringify(cfg.body(prompt)) });
      const raw = await aiPost(payload);
      const data = safeJsonParse(raw, null);
      if (!data) return { error: 'رد غير صالح من الجسر (aipost)' };
      const st = Number(data.status || 0);
      const parsed = safeJsonParse(data.body, null);
      if (st >= 400 || st === 0) {
        const msg = (parsed && parsed.error && (parsed.error.message || (parsed.error.error && parsed.error.error.message) || (typeof parsed.error === 'string' ? parsed.error : ''))) || String(data.body || '');
        return { error: 'HTTP ' + st + ': ' + msg.slice(0, 300) };
      }
      if (!parsed) return { error: 'رد غير صالح من الخدمة (ليس JSON)' };
      const text = cfg.parse(parsed);
      if (!text) return { error: 'رد فارغ من الخدمة' };
      return { text };
    } catch (e) { return { error: 'فشل الاتصال: ' + e }; }
  }

  function splitAnswerAndQueries(rawText) {
    const lines = String(rawText || '').split(/\r?\n/);
    let queries = [];
    const kept = [];
    for (const line of lines) {
      const m = line.match(/^\s*QUERIES\s*:\s*(.+)$/i);
      if (m) {
        queries = m[1].split('|').map(s => s.trim()).filter(Boolean).slice(0, 4);
      } else {
        kept.push(line);
      }
    }
    return { answer: kept.join('\n').trim(), queries };
  }

  let aiLastText = '';
  let aiSearchSeq = 0;

  async function aiSearch(query, modeOverride) {
    query = String(query || '').trim();
    if (!query) return;
    const seq = ++aiSearchSeq;
    const mode = modeOverride || S.aiSearchMode || 'answer';
    S.aiSearchMode = mode; save();

    if (!S.private) {
      const aiUrl = 'ai://' + query;
      hist = [{url: aiUrl, time: Date.now()}, ...hist.filter(x => x.url !== aiUrl)].slice(0, 100);
      store();
    }

    panel();
    row(['← العودة', show]);
    row(['🔍 سؤال جديد', () => {
      const q2 = prompt('اكتب سؤالك أو موضوع البحث:');
      if (q2 && q2.trim()) aiSearch(q2.trim(), mode);
    }]);

    const qCard = make($('page'), 'div', '', 'card');
    const qLabel = make(qCard, 'div', '🔍 ' + apiProviders[aiCurrentProvider()].name + (aiCurrentProvider() === 'gemini' && S.geminiModel ? ' · ' + S.geminiModel : ''));
    qLabel.style.cssText = 'font-size:12px;color:#8fdfe8;margin-bottom:6px;direction:auto';
    const qText = make(qCard, 'div', query);
    qText.style.cssText = 'font-size:15px;color:#effcff;line-height:1.6;direction:auto;font-weight:500;word-break:break-word';

    const modeGrid = make(qCard, 'div', '', 'grid');
    modeGrid.style.marginTop = '10px';
    const modes = [
      ['answer', '⚡\nمباشر'],
      ['research', '📚\nبحث معمق'],
      ['compare', '⚖️\nمقارنة']
    ];
    modes.forEach(([mKey, mLbl]) => {
      const b = make(modeGrid, 'button', (mode === mKey ? '✓ ' : '') + mLbl);
      b.onclick = () => aiSearch(query, mKey);
    });

    const resCard = make($('page'), 'div', '', 'card');
    const loading = make(resCard, 'div', '⏳ جاري البحث والتحليل…');
    loading.style.cssText = 'text-align:center;padding:30px 10px;color:#8fdfe8;font-size:15px';

    const r = await aiCall(buildSearchPrompt(query, mode));
    if (seq !== aiSearchSeq) return; // تجاهل نتيجة قديمة إذا بدأ بحث أحدث
    resCard.textContent = '';

    if (r.error) {
      aiLastText = '';
      const err = make(resCard, 'div', '⚠️ ' + r.error);
      err.style.cssText = 'color:#ffb4b4;font-size:14px;line-height:1.7;direction:auto;padding:14px 0;word-break:break-word';
      const g = make(resCard, 'div', '', 'grid');
      g.style.marginTop = '10px';
      tile(g, '🔄\nإعادة المحاولة', () => aiSearch(query, mode));
      tile(g, '⚙️\nالإعدادات', () => alert('افتح القائمة → ⚙️ إعدادات AI'));
      tile(g, '🌐\nبحث Google', () => open('https://www.google.com/search?q=' + encodeURIComponent(query)));
    } else {
      const parsed = splitAnswerAndQueries(r.text);
      const finalText = parsed.answer || r.text;
      aiLastText = finalText;
      const ans = make(resCard, 'div', finalText);
      ans.style.cssText = 'font-size:15px;color:#effcff;line-height:1.8;white-space:pre-wrap;direction:auto;word-break:break-word';

      const div = make(resCard, 'div');
      div.style.cssText = 'height:1px;background:#1d5962;margin:14px 0';

      const g = make(resCard, 'div', '', 'grid');
      tile(g, '📋\nنسخ الرد', () => { if (aiLastText) { copyTextAI(aiLastText); alert('تم نسخ الرد'); } });
      tile(g, '🔄\nإعادة السؤال', () => aiSearch(query, mode));
      tile(g, '🌐\nبحث الويب', () => open('https://www.google.com/search?q=' + encodeURIComponent(query)));

      const queries = parsed.queries.length ? parsed.queries : [query + ' شرح', query + ' مقارنة', query + ' مراجعة'];
      const srcCard = make($('page'), 'div', '', 'card');
      make(srcCard, 'h3', '🔗 متابعة البحث في الويب');
      const sg = make(srcCard, 'div', '', 'grid');
      queries.forEach(sq => tile(sg, '🔍\n' + sq, () => open('https://www.google.com/search?q=' + encodeURIComponent(sq))));
    }
  }

  window.aiSearch = aiSearch;
  window.aiCall = aiCall;
  if (!tab().url) show();
});
