# JOB Android

Current version 0.15: three ways of searching, one profile, and a reader for lists the person scrolls.

- **⚡ Quick search** reads all sources in `app/src/main/assets/feeds.json` at once (2 to 4 minutes), filters by the profile and shows one list. The app loads this file live from the `main` branch, so a source can be added or repaired without a new APK; the copy in the APK is the fallback. Only public feeds, APIs and pages whose rules allow it are listed. LinkedIn, jobs.ch, jobup.ch, Indeed and Talent.com forbid automation and stay manual.
- **▶ Agent** opens allowed sites in the visible browser and lets the AI read them one by one.
- **Speed 1× / 2× / 3×**: a button that takes the place of ⚡ while the agent works. Above 1× the AI picks from lists and judges advertisements in the background (at most 3 or 5 questions behind, 4 at once), nothing is shown over the pages, and the verdicts wait in the results; the pauses are shorter too. The AI is the slow part: 15 to 25 seconds a question against under 3 for a page. A 429 puts it back to 1×.
- **☰ → Workday** is the same agent on a round of its own: only the employers in `app/src/main/assets/agent-workday.json` (also read live from `main`), one search page per employer and topic, 8, 5 or 3 seconds between any two pages, by speed. Three refusals or unreadable lists in a row end the round. A round stops at the AI limit; the next one goes on with what was not visited in the last 6 hours.
- **List reader** (`ScreenReader`, `ScreenAds`): on LinkedIn the person signs in and scrolls; after a tap on "Чети списъка, докато скролвам" the app photographs its own window, reads the words on the phone (ML Kit, no server), deletes the picture and keeps title, company and place. It never scrolls, taps or asks the site for anything. What fits the profile is looked up in the open index (`QuickSearch.addSeen`) for the full text and the employer's address. A screenshot shared with the app is read the same way.
- **Morning check** (`DailyCheck`): off until the person agrees; around 6:40, notifies only when something new fits.

| File | Task |
|---|---|
| `Feeds` | interprets `feeds.json` (JSON or HTML sources, robots.txt respected) |
| `JobFilter`, `Language`, `Places` | words to search and to exclude, language of the advertisement and languages it demands, places |
| `QuickSearch` | runs the sources, joins duplicates, remembers results per profile |
| `Found`, `found.html` | the ⚡ button and its page. Under each job: which search word brought it, and "Не е за мен", which asks why and says how many jobs each answer hides |
| `Tune` | changes the filters of the profile from that question; the last change can be undone |
| `Look` | buttons: at least 48dp high, never cut, a menu line says what it does |
| `T`, `en.json` | Bulgarian and English. Texts stand in the code in Bulgarian, `en.json` has the English of each; a missing one shows in Bulgarian. The AI writes in the same language |
| `Saved` | jobs kept with the old manual tools |
| `Ai` | the free models of the AI Workshop: Llama 3.3 70B and GPT-OSS 120B both read an advertisement and a "no" needs both, GPT-OSS 120B also picks from lists and turns a CV into a profile |
| `CvReader`, `CvText`, `cv.html` | words of a PDF (pdf.js, downloaded in CI and checked by SHA-256), .docx or text CV, read on the phone |
| `OwnKey`, `OwnKeyScreen` | an AI key of the person's own (OpenAI, Anthropic, Google, OpenRouter, Groq, Mistral, DeepSeek, BgGPT or any OpenAI-compatible address): straight from the phone to the service, instead of the free AI or after it; same rules as `docs/ownkey.mjs` |

Filter rules: a line of search words matches when all its words stand close together in the title. An advertisement written in a language outside the profile is hidden even if it demands no language. Everything hidden is listed with its reason at the bottom of the page.

**Permissions:** INTERNET, ACCESS_NETWORK_STATE, POST_NOTIFICATIONS and RECEIVE_BOOT_COMPLETED (both for the morning check). Profiles and results stay on the phone; the profile and the text of an advertisement go to the AI. When a profile is filled from a CV, its text goes there too, without email, phone and links. The CV is never uploaded to this repository.

**Signing:** from 0.10.1 every build carries one permanent key, so a new version installs over the old one and the data stays. `signing.enc` is that key, encrypted with the secret `ADZUNA_APP_KEY`; CI made it once (`signing.sh`). **Before changing `ADZUNA_APP_KEY`**, first keep the old value under a new secret name and point the workflow step to it, otherwise the build stops. Losing the key means uninstalling the app once more.

A local build needs `pdf.min.js` and `pdf.worker.min.js` in the assets, see the CI step; without them only PDF reading fails.

---

The notes below describe the older hand-driven tools (☰ → Стари ръчни инструменти).

A lightweight, visible Android WebView job-collection assistant. It **does not replace** the `src/` matching pipeline or GitHub Pages at https://emillion-lab.github.io/JOB/. It uses the original JOB page for remote reports. A manually selected employer posting can be read and scored locally with a **keyword-only** heuristic (not an AI verdict) and saved privately on the phone.

## Build APK

Upload the full JOB repository to GitHub, including `android-app/` and `.github/workflows/android-apk.yml`. Go to **Actions > Build JOB Android APK > Run workflow**, open the completed run, download artifact **JOB-Browser-debug-APK**, unzip it, and install `app-debug.apk` on Android. This is a debug-signed development build, not a Play Store production release.

Or open `android-app/` in Android Studio (JDK 17, Android SDK 35) and choose **Build > Build APK(s)**. The APK will appear under `app/build/outputs/apk/debug/`.

## Operation

- **JOB табло**: opens the existing live GitHub Pages dashboard.
- **Google / Bing**: prepares a search query (try `"service delivery manager" remote EU site:careers.example.com`) and opens real search results for manual discovery. No automated search engine result scraping. Add a discovered employer posting URL via **+ Отворен URL**.
- **Работодатели**: first-party careers directory: ServiceNow, Swisscom, Accenture, IBM, SAP, Datadog, Canonical, Elastic, Companial, Ashby, Siemens, DXC, Capgemini, Red Hat, Microsoft. **+ Всички в списъка** adds the employer career URLs, but company job-list pages are *not* scored as individual job postings.
- **Старт / Full speed**: opens up to **250** user-confirmed permitted HTTPS URLs (4–30 seconds between pages), reads structured `JobPosting` when available, saves matches as local data. A listing page with no individual job information is *deferred* for HA. The app does not automatically search employer listing pagination or click job cards in this version.
- **Failure / CAPTCHA**: no bypass or automated recovery. A failing site is recorded and skipped so other sites continue. An HTTP 403/429 also prevents automated re-polling of that host during the session. The run finishes with a scrollable **Отчет / Resume HA** for every URL and its status. The report is saved across app restarts.
- **Resume HA**: choose all deferred sites in sequence or select one site. Each site opens with an attempt to restore the earlier scroll offset. You can interact with CAPTCHA yourself where allowed, then **Прочети** to inspect one job and **Следваща** to mark your review complete and move to the next. This is human-led browsing, not a way to retry denied sources automatically.
- **Human assisted**: user manually scrolls, clicks, types, reads and approves. **Прочети** extracts an individual posting and asks whether to save it. **Сподели JSON** exports saved jobs through Android Share Sheet.
- **Share from another app**: shares an HTTPS URL into JOB for manual inspection; sharing does not automatically extract content.

Matching scores are indicative keyword matches against a subset of the existing JOB professional profile (ITSM, ITIL, service delivery, incident/problem management, ServiceNow, AI operations). They cannot replace the existing server-side matching, CV analysis, LLM ranking, or job freshness verification. 

No accessibility service, no screen recording, no cookies read by native code, no credentials stored by the app, no anti-bot fingerprint spoofing. Website permissions and rate limits remain in force. Browser WebView's own website storage and session cookies behave normally.

## Employer-first discovery via existing GitHub JOB engine

The original `src/sources/ats.mjs` adapters for **Greenhouse, Lever, Ashby, Workable, SmartRecruiters and Recruitee** are preserved. Verified example board slugs were added for **Datadog** and **Canonical** (Greenhouse), **Companial** (Lever), and **Ashby** (Ashby). Live availability of each board cannot be confirmed from this container; invalid or empty boards are reported by the existing engine, and should be removed if invalid.

Two optional *official-feed only* adapters are added:

- `personio`: enter confirmed Personio XML board slugs in `config/settings.json`, e.g. `"personio":{"enabled":true,"boards":["company-slug"]}`. The employer must have enabled the public XML feed.
- `teamtailor`: enter confirmed RSS URLs of the form `https://<employer-career-host>/jobs.rss`, e.g. `"teamtailor":{"enabled":true,"feeds":[{"url":"https://example.teamtailor.com/jobs.rss","company":"Example"}]}`. Teamtailor documents that the RSS feed is supported, may be limited to 100 entries by default and supports `offset` and `per_page` parameters. No URL is activated without an employer/source being verified.

This complements the Android screen: approved feeds can return *all published jobs on a board* for the existing dedupe, language filtering, prefilter, LLM, and report, whereas individual Android WebView captures can be exported locally. Google is a human-assisted **discovery source**, not an unrestricted automated crawling interface.

## Technical limitations

Not all sites run normally in Android WebView; websites can refuse embedded browsers or automated access. Sites that do not authorize automated collection must be browsed manually and their jobs shared or added with permission. Delay avoids overloading permitted sources; it does **not** prevent detection or overcome bans. URL limit is 250 per run (not 250 automatically extracted vacancies). One opening/scan does not guarantee coverage of a multi-page company board. For app release, signing, device testing and security review are required.
