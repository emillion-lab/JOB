// Runs inside the opened page (evaluateJavascript). Reads and highlights only: it never clicks,
// fills in a form, signs in or dismisses a dialog. Everything returned is untrusted page data.
(function () {
  var oneLine = function (s) { return String(s || '').replace(/\s+/g, ' ').trim(); };
  var strip = function (html) {
    var d = new DOMParser().parseFromString(String(html || '').replace(/<(\/p|\/li|\/h\d|br)[^>]*>/gi, '$&\n'), 'text/html');
    var t = d.body ? d.body.textContent : '';
    return /<\w+[^>]*>/.test(t) ? new DOMParser().parseFromString(t, 'text/html').body.textContent : t;
  };
  var bodyText = function () { return (document.body && document.body.innerText) || ''; };

  function posting() {
    var found = null;
    var walk = function (x) {
      if (found || !x || typeof x !== 'object') return;
      if (Array.isArray(x)) { x.forEach(walk); return; }
      if (String(x['@type'] || '').toLowerCase().indexOf('jobposting') >= 0) { found = x; return; }
      if (x['@graph']) walk(x['@graph']);
    };
    document.querySelectorAll('script[type="application/ld+json"]').forEach(function (n) {
      try { walk(JSON.parse(n.textContent)); } catch (e) { /* broken markup on the site */ }
    });
    return found;
  }

  window.__jobAgent = {
    // A challenge page is short and says so. A captcha widget on an apply form is not a challenge.
    state: function () {
      var t = bodyText();
      var wall = /just a moment|attention required|access denied|are you a robot|captcha/i.test(document.title) ||
        (t.length < 1500 && /verify (that )?you are (a )?human|complete the captcha|checking your browser|security check|unusual traffic|потвърдете, че сте човек/i.test(t));
      // __jobOld is set on the page being left, so a slow network cannot make the agent read it again.
      return JSON.stringify({ url: location.href, length: t.length, wall: wall, old: !!window.__jobOld });
    },

    list: function (pattern) {
      var re = new RegExp(pattern), byUrl = {}, out = [];
      document.querySelectorAll('a[href]').forEach(function (a) {
        var url = a.href.split('#')[0].split('?')[0];
        if (!re.test(url)) return;
        var title = oneLine(a.innerText || a.getAttribute('aria-label') || a.title);
        var card = a.closest('li,article,tr,[class*="card"],[class*="job"]') || a.parentElement;
        var heading = !title && card && card.querySelector('h1,h2,h3,h4,h5,h6');
        if (heading) title = oneLine(heading.innerText);
        var context = oneLine(card && card.innerText).slice(0, 220);
        var known = byUrl[url];
        if (!known) { known = byUrl[url] = { url: url, title: '', context: context }; out.push(known); }
        if (title.length > known.title.length) known.title = title.slice(0, 160);
        if (!known.context) known.context = context;
      });
      return JSON.stringify(out.filter(function (x) { return x.title || x.context; }).slice(0, 60));
    },

    mark: function (urls) {
      var first = null;
      document.querySelectorAll('a[href]').forEach(function (a) {
        if (urls.indexOf(a.href.split('#')[0].split('?')[0]) < 0) return;
        a.style.outline = '3px solid #12b981'; a.style.outlineOffset = '3px'; a.style.borderRadius = '4px';
        if (!first && a.offsetParent) first = a;
      });
      if (first) first.scrollIntoView({ behavior: 'smooth', block: 'center' });
      return true;
    },

    // Link from a board's excerpt to the employer's own advertisement.
    original: function () {
      var links = Array.prototype.filter.call(document.querySelectorAll('a[href^="https://"]'), function (a) {
        return a.hostname !== location.hostname && /[?&]utm_source=/.test(a.href) &&
          /apply|original|full|employer|posting|кандидатств/i.test(oneLine(a.innerText) + ' ' + a.className);
      });
      return links.length ? links[0].href : '';
    },

    read: function () {
      var job = posting(), ld = job ? strip(job.description).trim() : '';
      var main = document.querySelector('main') || document.querySelector('article');
      var seen = (main && main.innerText.length > 600) ? main.innerText : bodyText();
      var company = job && job.hiringOrganization;
      if (company && typeof company === 'object') company = company.name;
      var place = '';
      try { place = job ? JSON.stringify([job.jobLocationType, job.jobLocation, job.applicantLocationRequirements]).slice(0, 500) : ''; } catch (e) { place = ''; }
      var pay = '';
      try { pay = job && job.baseSalary ? JSON.stringify(job.baseSalary).slice(0, 300) : ''; } catch (e) { pay = ''; }
      var h1 = document.querySelector('h1');
      var text = ld.length > 600 ? seen.slice(0, 700) + '\n---\n' + ld : seen;
      return JSON.stringify({
        url: location.href, title: oneLine((job && strip(job.title)) || (h1 && h1.innerText) || document.title).slice(0, 200),
        company: oneLine(company).slice(0, 140), place: place, pay: pay,
        text: text.replace(/[ \t\u00a0]+/g, ' ').replace(/\n\s*\n+/g, '\n').slice(0, 9000)
      });
    },

    // Slow visible scroll, so the person can follow what is being read.
    glide: function (ms) {
      clearInterval(window.__jobGlide);
      var end = Math.min(document.documentElement.scrollHeight - innerHeight, innerHeight * 6), from = scrollY, t0 = Date.now();
      window.__jobGlide = setInterval(function () {
        var k = Math.min(1, (Date.now() - t0) / ms);
        window.scrollTo(0, from + (end - from) * k);
        if (k === 1) clearInterval(window.__jobGlide);
      }, 40);
      return true;
    },

    banner: function (head, body, color) {
      clearInterval(window.__jobGlide);
      var old = document.getElementById('__job_banner'); if (old) old.remove();
      var box = document.createElement('div'); box.id = '__job_banner';
      box.style.cssText = 'position:fixed;left:8px;right:8px;bottom:12px;z-index:2147483647;padding:12px 14px;border-radius:12px;' +
        'font:15px/1.4 sans-serif;color:#fff;text-align:left;box-shadow:0 6px 24px rgba(0,0,0,.45);background:' + color;
      var b = document.createElement('div'); b.style.cssText = 'font-weight:700;color:#fff'; b.textContent = head; box.appendChild(b);
      if (body) { var p = document.createElement('div'); p.style.cssText = 'margin-top:4px;color:#fff'; p.textContent = body; box.appendChild(p); }
      (document.body || document.documentElement).appendChild(box);
      return true;
    }
  };
})();
