# Figma UI corrections

31 October 2026. Release 1.8.1, version code 10. Application changes are local on
`codex/layout-refresh`, above the published privacy cleanup.

## Implemented

- Separate, unlabeled Import and Search circles flank the central tab pill.
  Inactive actions/tabs use Mage line icons; active states use filled icons.
  Available design icons are exported SVG assets, rendered locally with Coil SVG.
- The compact mini-player fills its background with playback progress. Scanning
  animates a short stroke around its edge, without a scanning text bar. Its scan
  state remains available to accessibility services. Opening Search no longer
  starts another library scan.
- Search uses a full-height page and the same theme background as Library,
  Profile and Settings. Its field does not expand into a second animated panel;
  keyboard insets are handled once by the app shell.
- Default Settings omits the duplicate profile header. Default Profile clips the
  photo and placeholder background to a circle, uses the exported level badge,
  shows a thin experience bar, and removes the extra level-progress card and
  explanatory captions. Period controls form one compact segmented row. The
  chart fits above the dock without duplicated system-bar padding.
- Mode choices are simply Minimal and Default. The layout picker uses exported
  design icons with slimmer previews. Sort rows remain neutral except for the
  selected option; only the selected direction has a blue background.
- Wooden surfaces sample the supplied photographic reference, with a shelf ledge
  and side frame. Wooden covers follow their source proportions. Both shelves
  have book-spine highlights; adaptive surfaces continue following the theme.
- Existing Minimal presentation remains available. Listening accounting and the
  MP4 memory-allocation fix remain in place.

## Verification

- Settings and book overview host tests: 18 passed, zero failures.
- Debug and signed Play release APK/AAB builds passed. APK and bundle signatures
  were verified against the existing upload key.
- The signed release installed over the prior code-9 release and launched
  successfully; package metadata reports 1.8.1/code 10, min API 28, target API 36.
- API 36 emulator checks covered light/dark screens, active/line tab states,
  layout and sort sheets, photographic wood, book-spine treatment and profile
  photo selection. The selected photo remained circular after process restart.
- Search with the keyboard visible returned matching fixture books. Its input
  bounds were identical before and after typing. The page and dock backgrounds
  remained uniform above the system keyboard.
- Native symbols for the four available DataStore ABIs are embedded in the AAB.
  The upstream graphics library does not provide recoverable debug symbols.
- Fixture book covers were installed into synthetic emulator data only. User
  book covers and profile pictures remain dynamic; no sample library is shipped.

Release artifacts, screenshot evidence and logs are kept outside the repository
in the ignored local artifact area. No Play publication was performed.

## Wooden shelf follow-up: 1.8.2 / code 11

Each monthly section now starts with one photographic wooden top board. Rows within the section have no external gaps, so the frame continues down through adjoining shelves. Side rails are 8 dp, twice the previous 4 dp, with an additional 4 dp of horizontal clearance between the covers and the inside of each rail (12 dp total inset). Adaptive and other layouts keep their previous spacing. Checked with a two-row October fixture and a separate September fixture; signed APK/AAB builds passed.

## Library indicator follow-up: 1.8.3 / code 12

Default 2×2 and 3×3 grids reuse the original GridBook component, restoring cover/title/author placement, the 22 dp playback badge with 14 dp icon, and the 4 dp progress bar with remaining time. New row, card and shelf layouts use one bottom overlay row with centered 32 dp playback and percentage badges and a 22 dp filled Mage headphone. The original grid badges also use the filled Mage path while retaining their dimensions. Shelf chooser glyphs derive from the existing 2×2 Card asset; Wood adds top/middle/bottom boards, and Adaptive adds middle/bottom boards.

Verification: debug and signed APK/AAB builds passed; upload signatures verified; release installed over code 11. Emulator screenshots checked the restored grid progress/remaining-time row, filled headphones, aligned shelf badges on partially listened fixtures, and both revised shelf chooser icons.

## Row progress and title alignment: 1.8.4 / code 13

Row view uses a 4 dp progress bar and remaining time beside the cover; its percentage badge is removed. Non-shelf layout rows align cards at the top. Grid titles reserve two lines, leaving empty space below shorter titles so author baselines and progress rows line up. Card titles also reserve two lines. App typography uses paragraph line breaking, with balanced heading line breaks for library titles to reduce isolated last words. A minimum of two words per line cannot be guaranteed when the available width, font scale, or word length prevents it.

Verification: debug and signed APK/AAB builds passed; signatures verified and release upgraded over code 12. Emulator checks confirmed Row progress bars without percentage badges, plus a two-line/one-line grid title pair with identical author bounds (top and bottom), aligned covers and progress rows.
