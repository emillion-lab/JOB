# JOB Android Browser — companion to existing JOB

A lightweight, visible Android WebView job-collection assistant. It **does not replace** the `src/` matching pipeline or GitHub Pages at https://emillion-lab.github.io/JOB/. It uses the original JOB page for remote reports. A manually selected employer posting can be read and scored locally with a **keyword-only** heuristic (not an AI verdict) and saved privately on the phone.

## Build APK

Upload the full JOB repository to GitHub, including `android-app/` and `.github/workflows/android-apk.yml`. Go to **Actions > Build JOB Android APK > Run workflow**, open the completed run, download artifact **JOB-Browser-debug-APK**, unzip it, and install `app-debug.apk` on Android. This is a debug-signed development build, not a Play Store production release.

Or open `android-app/` in Android Studio (JDK 17, Android SDK 35) and choose **Build > Build APK(s)**. The APK will appear under `app/build/outputs/apk/debug/`.

An APK is not included in this source archive; the container cannot access the Android SDK and Maven/Google artifact servers required for an actual build. The GitHub Actions workflow is supplied for that build, but has not been executed or device-tested here.

## Operation

- **JOB табло**: opens the existing live GitHub Pages dashboard.
- **Google / Bing**: prepares a search query (try `"service delivery manager" remote EU site:careers.example.com`) and opens real search results for manual discovery. No automated search engine result scraping. Add a discovered employer posting URL via **+ Отворен URL**.
- **Работодатели**: first-party careers directory: ServiceNow, Swisscom, Accenture, IBM, SAP, Datadog, Canonical, Elastic, Companial, Ashby, Siemens, DXC, Capgemini, Red Hat, Microsoft. **+ Всички в списъка** adds the employer career URLs, but company job-list pages are *not* scored as individual job postings.
- **Старт / Full speed**: opens up to **250** user-confirmed permitted HTTPS URLs (4–30 seconds between pages), reads structured `JobPosting` when available, saves matches as local data. A listing page with no individual job information is *deferred* for HA. The app does not automatically search employer listing pagination or click job cards in this version.
- **Failure / CAPTCHA**: no bypass or automated recovery. A failing site is recorded and skipped so other sites continue. An HTTP 403/429 also prevents automated re-polling of that host during the session. The run finishes with a scrollable **Отчет / Resume HA** for every URL and its status. The report is saved across app restarts.
- **Resume HA**: choose all deferred sites in sequence or select one site. Each site opens with an attempt to restore the earlier scroll offset. You can interact with CAPTCHA yourself where allowed, then **Прочети** to inspect one job and **Следваща** to mark your review complete and move to the next. This is human-led browsing, not a way to retry denied sources automatically.
- **Human assisted**: user manually scrolls, clicks, types, reads and approves. **Прочети** extracts an individual posting and asks whether to save it. **Сподели JSON** exports saved jobs through Android Share Sheet.
- **Share from another app**: shares an HTTPS URL into JOB for manual inspection; sharing does not automatically extract content.

Matching scores are indicative keyword matches against a subset of the existing JOB professional profile (ITSM, ITIL, service delivery, incident/problem management, ServiceNow, AI operations). They cannot replace the existing server-side matching, CV analysis, LLM ranking, or job freshness verification. No cloud LLM calls, no background crawling, no synchronized save to GitHub in v0.1.

**Permissions:** INTERNET only. No accessibility service, no screen recording, no cookies read by native code, no credentials stored by the app, no anti-bot fingerprint spoofing. Website permissions and rate limits remain in force. Browser WebView's own website storage and session cookies behave normally.

## Employer-first discovery via existing GitHub JOB engine

The original `src/sources/ats.mjs` adapters for **Greenhouse, Lever, Ashby, Workable, SmartRecruiters and Recruitee** are preserved. Verified example board slugs were added for **Datadog** and **Canonical** (Greenhouse), **Companial** (Lever), and **Ashby** (Ashby). Live availability of each board cannot be confirmed from this container; invalid or empty boards are reported by the existing engine, and should be removed if invalid.

Two optional *official-feed only* adapters are added:

- `personio`: enter confirmed Personio XML board slugs in `config/settings.json`, e.g. `"personio":{"enabled":true,"boards":["company-slug"]}`. The employer must have enabled the public XML feed.
- `teamtailor`: enter confirmed RSS URLs of the form `https://<employer-career-host>/jobs.rss`, e.g. `"teamtailor":{"enabled":true,"feeds":[{"url":"https://example.teamtailor.com/jobs.rss","company":"Example"}]}`. Teamtailor documents that the RSS feed is supported, may be limited to 100 entries by default and supports `offset` and `per_page` parameters. No URL is activated without an employer/source being verified.

This complements the Android screen: approved feeds can return *all published jobs on a board* for the existing dedupe, language filtering, prefilter, LLM, and report, whereas individual Android WebView captures can be exported locally. Google is a human-assisted **discovery source**, not an unrestricted automated crawling interface.

## Technical limitations

Not all sites run normally in Android WebView; websites can refuse embedded browsers or automated access. Sites that do not authorize automated collection must be browsed manually and their jobs shared or added with permission. Delay avoids overloading permitted sources; it does **not** prevent detection or overcome bans. URL limit is 250 per run (not 250 automatically extracted vacancies). One opening/scan does not guarantee coverage of a multi-page company board. For app release, signing, device testing and security review are required.
