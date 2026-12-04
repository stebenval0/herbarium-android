# To do: Caretaken mode

From a study of how a senior phone handles large screens (2026-11-26). The full report with measurements stays private, outside this repo; nothing here is taken from that phone's code, art or wording. Hours are rough, for one person who knows the code, including a device check at text scale 1.0 and 3.0.

Things Herbarium decided on purpose stay: Home never scrolls, no Recent list in Caretaken, no swipes or long presses for the person, links stripped from texts.

## Before any publish

- [ ] Merge `next` (holds all of `calls-only`) into `main`.
- [ ] Test the new-contact alert live: save a test contact on the phone, check the helper gets the text, then delete the contact.

## Phase 1: small and safe (about 8 hours)

- [x] One label size across the 2 x 2 Home block, and across the two buttons in each letter. Today each button shrinks its own word, so Emergency ends up near 21 sp beside Phone at 36. Take the smallest size any of them needs and set it on all, as `HomeActivity.buildTabs` does for the tabs (`CarePages.fillFeed`, `CarePages.twoToOne`). 1 to 2 h.
- [x] Dial pad: draw Call outlined in sepia while the number is empty, filled once there is a digit. Keep the message for a tap anyway and for TalkBack (`DialActivity.show`). 1 h.
- [x] (Settled the other way: Emergency is the longer word, so it gets the wider part and both labels stay at one large size) Lock screen: with a call waiting at large sizes, give Open about two thirds of the row and Emergency the rest, instead of equal halves (`LockActivity`). 0.5 h.
- [x] "Clear them all" (shade and summary sheet) clears everything at once with no way back. Add an undo in place of the cleared cards, or a confirmation with the safe choice first (`Shade`, `HomeActivity.openNotes`). 1 to 2 h.
- [x] Helper hold: show how much of the 3 seconds is left, and vibrate briefly when settings open (`HomeActivity.buildHome`). 1 h.
- [x] Contrast: the day gold fill #9a7428 under the light label is 3.63:1; about #86651f reaches 4.58:1. Sage #4f735a on paper is 4.21:1; about #4a6d55 reaches 4.59:1. Check night mode too (`Theme`, `Ui.primary`). 1 h.
- [x] (Messages, People, a text card is a letter) One name per thing once chosen (question 1): Home says "Texts", the page and 1.0 tile say "Messages", a card is "A letter"; people are "People", "Contacts" and "Everyone" in different places (`CarePages`, `HomePages`, content descriptions). 1 h.

## Phase 2: new behaviour, still contained (about 3 to 4 days)

- [x] Undo after "Done" and "Not now" on Home. The card shrinks to one line with the name and an Undo button, kept until the person's next action, no timer. Needs the reverse of `Missed.aside` and `HomePages.putAway`, with a check in `tests/Checks.java`. 4 to 6 h.
- [x] Dial pad: show the contact's name under the typed number when it matches, via `PhoneLookup` on a background executor. Nothing extra for unknown numbers and no offer to save them (`DialActivity`). 3 h.
- [x] Dial pad in emergency mode: name the number on the Call button. Small.
- [x] Call screen: quieter and louder buttons under Speaker and Mute, stepping through `VolumeCard.step` with the level shown (`CallActivity`). 3 h.
- [x] Speak the caller's name once when it rings (question 2): slowly, on the ring stream, stopped by a volume key or Answer. For a number with no name, a short phrase rather than the digits. A setting in `AccessActivity`. 4 to 6 h.
- [x] A page after a call (question 3): the name, how long it lasted, Call again and Home. It stays until tapped, or for well over 5 seconds. Today the screen closes as soon as the call ends. 4 to 6 h.
- [x] Conversations at big sizes: cut the 40 dp bubble side margin to about 12 dp when `t.large()`, and add a ceiling for reading text if wanted (question 4) (`ThreadActivity`, `CarePages.callRow`). 2 to 3 h.
- [x] "Read it to me" on a received text, reusing the summary voice (`ThreadActivity`). 2 h.

## Phase 3: larger (a week or more)

- [x] Settings: a first page of six to eight sentence rows (text size and touch, calls, texts, Caretaken, notifications, protection, updates), each opening its own page. When a row can't act yet, a line under it says why (`AccessActivity`). 2 to 3 days.
- [x] Daily check-in to the helper, if wanted (question 5): one question at a set time, three answers and a skip for the day, sent through the `Report` path. 2 to 3 days, plus a decision on consent.
- [x] Practice pages from setup reachable again (question 9). 1 day.

## Not doing

- Fixed px sizes or a forced font scale. Real text scaling is the core promise.
- Fixed-height sheets and fixed-width buttons.
- Swipe to answer or ignore.
- Screens or messages that close on a timer.
- Grey secondary text below 4.5:1, small unread dots, tiny badge numbers.
- Options sheets on screens with nothing to put in them.
- A full contact editor, blocking or deleting in the person's hands. Those stay helper decisions.
- The destructive choice first, or dialogs that close on an outside tap.
- Showing links in texts.
- Anyone else's colours, icons, art, wording or code.

## Open questions for the owner

Not answered yet. Built on 2026-12-03 with these defaults, each easy to change: Messages and People, a text card is a letter; say the name, on by default in Caretaken; a page after a call with Call again and Home; ceiling 2.2x; check-in yes, off until a helper switches it on; Emergency texts the helper after the call is placed; no photos or voice notes for now; no letters under the digits; practice for helpers; confirmation for Clear them all.


1. "Messages" or "Texts"? "People" or "Contacts"? Is a text card still a letter?
2. Speak the caller's name on ring, and on by default in Caretaken?
3. A page after a call: yes or no, how long, and only Call again and Home?
4. A ceiling for conversation text at the biggest sizes, and where (2x, 2.2x, 2.5x)?
5. A daily check-in to the helper, and how is consent asked and shown?
6. Should Emergency also tell the helper, or stay a plain emergency call?
7. Sending a photo or a short voice recording?
8. Letters under the dial pad digits?
9. Practice pages later: for the person, or only the helper?
10. Undo or confirmation for "Clear them all"?

## Before releasing 0.2.3.8 (branch `next`, built 2026-12-03, not yet on any phone)

- [ ] Install `next` on the moto and look at every new screen at 1.0 and 3.0, day and night (`./build.sh --screens ZY22JBNQ7K` covers Settings pages, Acta, the check-in page).
- [ ] A fresh setup on the GrapheneOS Pixel, Caretaken, end to end.
- [ ] Real calls: the spoken name while ringing (and a volume button stopping it), Quieter and Louder on a call, the dial pad name lookup.
- [ ] Pull the old app's APK (`com.herbarium.phone`) and compare its reader and planner with Acta and Tomorrow before uninstalling it. The Economist sends a robot check to apps, so its stories open on its own page.
- [ ] Pair the moto with the computer (`herbarium-link-pair`), then: summary in `herbarium-link status`, `herbarium-link text`, `clip`, `ring`, a shared file and words, remote mode and lock from Settings. If Wi-Fi can't reach the computer: `sudo ufw allow from 192.168.0.0/16 to any port 7462 proto tcp`.
- [ ] Merge `next` into `main`, then `./publish.sh "notes" 0.2.3.8` (marks it latest and checks the update link).

## Home and look (branch `look`, off `next`, built 2026-12-03, not yet on any phone)

Chosen by a three-way debate (the person who finds phones hard, the owner as a daily user, the maintainer). Every choice defaults to how the phone was before, and lives on one Settings page, "Home and look", behind the helper PIN on a Caretaken phone.

- [ ] Arrange: "Arrange this chapter" at the foot of a chapter opens it in Settings. Move to…, Hide, Keep on Home, and one Undo line. Check the first move leaves every other app where it was, that hidden apps still turn up in Find an app, and that Home sorts again on return.
- [ ] Plates keyed to the chapter's name, so a chapter keeps its picture when others empty or move (on a phone with an empty chapter, some plates change once). "Same all year" keeps today's flowers and stars.
- [ ] Up to four apps on Home under the clock (ordinary Home only); Clausus-blocked ones don't show. Check Home at 3.0.
- [ ] Calmer motion: sheets and the shade appear in place, tapped tabs jump; on by default when Caretaken. Swipes still glide.
- [ ] Under the clock, "The time in words": "Ten past four, Tuesday afternoon", shortening to "Tuesday afternoon", then the short date, when it won't fit one line. Check at 3.0 and in Caretaken's big one-line header.
- Left for later, from the debate: accent colours (setup and the Calls page teach "the gold button"), your own chapters (seals, plates and sorting assume the fixed names), a second typeface (it changes line breaks everywhere), backing up the setup (it holds the helper's settings; needs a security look), apps on Caretaken Home (its 2×2 block already fills the screen), ordering apps inside a chapter.

## Your apps, in Herbarium (branch `daily`, off `look`, built 2026-12-03, not yet on any phone)

The apps used every day, drawn on Herbarium's own pages (no Android widgets). Each part has a switch in Settings, Home and look; off on a Caretaken phone until a helper turns it on. Apps Clausus is holding back never show.

- [ ] What's playing (Daily.Playing): YouTube Music and a podcast app on Home, the lock screen (controls only, nothing opens before unlocking) and the shade. Pause, Play, Previous, Next; the card goes when the app stops.
- [ ] Each app's shortcuts: "More" beside an app in its chapter. Check Maps, Gmail, Discord, Claude, Keep, YouTube Music actually publish some (needs Herbarium as Home). Keep one on Home from Settings › Home and look › the chapter.
- [ ] Answer messages here: "Reply to …" and "Mark read" on summary cards. Try Discord, Gmail, Outlook, Google Messages; each app wires these a little differently. Reply needs the note to have arrived since Herbarium last started.
- [ ] Live lines: Maps directions, a Lyft ride, a kitchen timer. Check the line updates and goes away.
- [ ] Opened often: after a few days, Settings › Home and look suggests the most-opened apps for Home (counted only on the phone).
- [ ] Encyclopedia (Reading & TV, and "Look up … in the encyclopedia" under Find an app): search, read, Read it to me, the article's own page.
- Not done, on purpose: Android widgets (their own look, ignore text size and night), reading other apps' screens.

## The computer's side (herbarium-arch, one session at a time)

- [ ] tokens.json there: take day sage #4a6d55 and the new gold-fill colours from this repo's tokens.json (the phone build prints the differences).
- [ ] A Phone section on the dashboard from ~/.local/state/herbarium/phone.json (letters, calls to return, battery), with Text, Ring and Send clipboard.
- [ ] Move computer/ (herbarium-link, its pairing script and unit) into herbarium-arch's installer.
- [ ] The link polls: with the phone's screen off, a ring or text from the computer can wait about a quarter of an hour. A push channel would fix that.

## From the emulator testers (2026-12-03), not yet done

Fixed already: Android 11 crashes in Acta and the Encyclopedia (plus a build check, tools/apicheck.py), taps on the top strip,
Home closing the shade, Clear them all clearing only what was shown, Home scrolling back to the top after Find, Home redrawing
when the screen changes, wide screens (column at most 620dp, tabs above the taskbar), Settings built once, lock summary off the main thread.

Also fixed: the call screen stops growing at 1.5x so Hang up is always whole (checked at 3.0).

Still open, worst first:
- Voice-first keyboard at 2.0 and above: "Letters", "Undo" and "Send" are cut off or gone, so someone whose voice typing fails can't reach the letters.
- "Call ended" page at 3.0 loses its Home button (check it now that the call screen is capped).
- Home at 3.0: a missed call can hide behind "and one more waiting", which opens Messages where the call isn't.
- Helper PIN pad at 3.0: starts below the fold, digits cut in half in their keys.
- Day ochre warnings measure 2.0:1 (#c9a24a on #f1ead7), day gold about 3.4:1; "stronger contrast" changes neither.
- "For helpers: hold for settings" isn't reachable by Switch Access (not clickable).
- A text from an unsaved number hides under "Can wait: Unknown numbers" and Messages says "All answered". A real question from a stranger should be shown; the thread needs "Save this number".
- Herbarium's own "Unknown numbers" notice goes stale after the thread is read or answered.
- After a crash Android sometimes drops Herbarium as Home and Guard stays unbound with no word on screen. Say so on Home ("the shade is off: turn it back on") and offer the fix.
- Find an app: "wifi", "bluetooth", "brightness" should offer the matching Android page, not only the encyclopedia.
- Shade Brightness should be an in-shade slider, not Android's Display page.
- Size 3.0: Home is mostly header (date on two lines, weather, season); Settings titles all become 72sp; Encyclopedia search sits behind the keyboard; arranging cards triple their padding.
- "The time in words" at normal size showed only "Thursday evening" (Clock fallback too eager).
- Letters sheet doesn't redraw when notices arrive while it is open.
- Live lines: a notice with a custom view and no text (stock Clock timer) gives no line; fall back to "Clock · timer running".
- One shared Ui.card() and Ui.field(): card border is a day colour at night; Encyclopedia/Reply fields are stock Android.
- Gold marks the chosen option in choices(); use sage as the On pill does. "Finish setting up" bar only on the Settings index.
- Wording: Letters / See them all / Notifications; Softer vs Quieter; "Everyone" for People; "His Messages app"; New message vs Write a message; two things called Settings.
- Performance: Home's first frame about 1 s (paper bitmap 5.2 screens wide, decoded on the main thread); weather JSON parsed on the main thread on resume; Daily.Playing cross-process calls on the main thread.
- Setup town page: keyboard hides "Look it up", enter does nothing.
- Messages list at 3.0: long numbers shrink while the time stays large.
- Untested anywhere yet: Reply and Mark read, What's playing, live lines from real apps, "Opened often".
