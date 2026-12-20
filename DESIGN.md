---
name: Domovoy Hub
description: Working Orbit controls on neutral White surfaces for a hallway wall tablet.
colors:
  primary-light: "#4C6D13"
  primary-dark: "#B3DF5A"
  primary-fixed-dim: "#B3DF5A"
  on-primary-fixed: "#283D12"
  tertiary-fixed-light: "#FFE2D6"
  tertiary-fixed-dark: "#FFDCCE"
  tertiary-fixed-dim: "#FF865F"
  on-primary-light: "#FFFFFF"
  on-primary-dark: "#283D12"
  primary-container-light: "#EBF5D5"
  primary-container-dark: "#34451E"
  on-primary-container-light: "#4C6D13"
  on-primary-container-dark: "#D9F3AF"
  secondary-light: "#4E5D98"
  secondary-dark: "#AEBFFF"
  on-secondary-light: "#FFFFFF"
  on-secondary-dark: "#202C57"
  secondary-container-light: "#E1E6FF"
  secondary-container-dark: "#34436B"
  on-secondary-container-light: "#283A70"
  on-secondary-container-dark: "#E1E6FF"
  tertiary-light: "#9E492E"
  tertiary-dark: "#FF865F"
  on-tertiary-light: "#FFFFFF"
  on-tertiary-dark: "#4B241B"
  tertiary-container-light: "#FFE2D6"
  tertiary-container-dark: "#57352C"
  on-tertiary-container-light: "#522819"
  on-tertiary-container-dark: "#FFDCCE"
  background-light: "#FAFAFC"
  background-dark: "#14171C"
  on-background-light: "#232735"
  on-background-dark: "#EDF0F5"
  surface-light: "#FAFAFC"
  surface-dark: "#14171C"
  on-surface-light: "#232735"
  on-surface-dark: "#EDF0F5"
  on-surface-variant-light: "#535A69"
  on-surface-variant-dark: "#B7C0CD"
  surface-container-lowest-light: "#F6F6F8"
  surface-container-lowest-dark: "#1A1E24"
  surface-container-low-light: "#F3F4F7"
  surface-container-low-dark: "#1D2229"
  surface-container-light: "#F0F1F4"
  surface-container-dark: "#20252D"
  surface-container-high-light: "#E7E9EE"
  surface-container-high-dark: "#29303A"
  surface-container-highest-light: "#DDE0E6"
  surface-container-highest-dark: "#333C48"
  outline-light: "#6C7180"
  outline-dark: "#8795A8"
  outline-variant-light: "#C6CAD4"
  outline-variant-dark: "#485363"
  error-light: "#9F2943"
  error-dark: "#FFB4C3"
  on-error-light: "#FFFFFF"
  on-error-dark: "#5E1B2C"
  error-container-light: "#FCE5E8"
  error-container-dark: "#422B33"
  on-error-container-light: "#6A1830"
  on-error-container-dark: "#FFB4C3"
typography:
  display-large: {fontFamily: "Manrope", fontSize: "64sp", lineHeight: "76sp"}
  display-medium: {fontFamily: "Manrope", fontSize: "52sp", lineHeight: "62sp"}
  display-small: {fontFamily: "Manrope", fontSize: "44sp", lineHeight: "52sp"}
  headline-large: {fontFamily: "Manrope", fontSize: "40sp", lineHeight: "48sp"}
  headline-medium: {fontFamily: "Manrope", fontSize: "34sp", lineHeight: "42sp"}
  headline-small: {fontFamily: "Manrope", fontSize: "28sp", lineHeight: "36sp"}
  title-large: {fontFamily: "Manrope", fontSize: "26sp", lineHeight: "32sp"}
  title-medium: {fontFamily: "Manrope", fontSize: "22sp", lineHeight: "28sp"}
  title-small: {fontFamily: "Manrope", fontSize: "18sp", lineHeight: "24sp"}
  body-large: {fontFamily: "Manrope", fontSize: "20sp", lineHeight: "28sp"}
  body-medium: {fontFamily: "Manrope", fontSize: "18sp", lineHeight: "24sp"}
  body-small: {fontFamily: "Manrope", fontSize: "16sp", lineHeight: "22sp"}
  label-large: {fontFamily: "Manrope", fontSize: "18sp", lineHeight: "24sp"}
  label-medium: {fontFamily: "Manrope", fontSize: "16sp", lineHeight: "20sp"}
  label-small: {fontFamily: "Manrope", fontSize: "16sp", lineHeight: "20sp"}
rounded:
  tile: "12dp"
  power: "50%"
  sheet-top: "20dp"
  range-thumb: "50%"
spacing:
  tile-outer: "6dp"
  tile-content: "20dp"
  home-content-gap: "8dp"
  home-content-padding: "16dp"
  navigation-horizontal: "24dp"
  navigation-vertical: "12dp"
  navigation-gap: "8dp"
  sheet-gap: "16dp"
  sheet-content: "24dp"
components:
  home-card: {rounded: "{rounded.tile}", padding: "{spacing.home-content-padding}"}
  power-touch-target: {size: "64dp"}
  power-disc: {size: "32dp", rounded: "{rounded.power}"}
  power-disc-compact: {size: "30dp", rounded: "{rounded.power}"}
  step-pill: {height: "40dp", segment-touch-target: "64dp"}
  slider-track: {height: "16dp"}
  slider-rail-outline: {height: "18dp"}
  slider-thumb-round: {size: "34dp", rounded: "{rounded.range-thumb}"}
  slider-thumb-oval: {width: "48dp", height: "28dp", rounded: "{rounded.range-thumb}"}
  temperature-marker: {size: "16dp"}
  slider-touch-target: {height: "64dp"}
  sheet: {padding: "{spacing.sheet-content}"}
---
# Design System: Domovoy Hub

## Overview

**Creative North Star: "Orbit controls, neutral White"**

A native Android control panel for short interactions at a hallway wall. Home is a dense grid of small summary cards; rooms carry the working sliders, and details carry every capability. The selected White scheme gives it neutral white and grey surfaces, dark readings and lime actions. The range controls use a continuous light-to-rich peach colour scale; the app mark uses the selected lime and peach palette.

The application follows Android’s light/dark setting: neutral White in light mode and graphite in dark mode, both with lime actions. No separate in-app theme selector is added. The existing Domovoy mark identifies the header and device sheets; its geometry remains intact and its colours follow the lime and peach palette.

**Key Characteristics:**

- Small Home summaries, real adjustment on room cards, full capabilities in details.
- Fixed branded navigation above the scrolling Home and room sections.
- Device illustrations, large readings and explicit command feedback; no reading or connection time labels.

The surface-specific layout and acceptance limits are recorded in [Orbit](docs/design/orbit-mint.md). [PanelTheme.kt](app/src/main/kotlin/ru/domovoy/PanelTheme.kt) owns the native colour and typography values.

## Colors

The Home button uses lime `#B3DF5A` with a dark `#283D12` glyph in both themes. Power is a small primary-container disc when confirmed on and a surface-container-high disc when off. Light-theme text and state marks use the darker green `#4C6D13`; dark-theme marks use lime.

Promoted readings, including the target temperature, use on-surface. Lime identifies active controls and selected navigation. All horizontal range rails use the same light-to-rich peach scale, from tertiary-fixed to tertiary-fixed-dim. Peach and lavender do not colour device readings. The app mark uses the selected lime and peach palette. White and grey surface roles separate the page, cards and details; the dark scheme uses graphite surfaces. Context and range labels use on-surface-variant; control outlines use outline, while quiet card borders and dividers use outline-variant.

Home cards normally use surface-container. Device failures may use error-container; stale or shared failures add an error outline. Home and room controls share the same surfaces and sizing. Power is accented only when the state is confirmed on.

**The Separate Error Rule.** Card failures use the separate pink-red error role and a dash; details and accessibility descriptions retain the reason. Unknown readings use a dash. Shared polling failure preserves the last known device state; a failed command stays local to that device.

The user selected neutral **White** from the [light-theme previews](app/src/test/kotlin/ru/domovoy/panel/LightThemePreviewTest.kt). The earlier **Porcelain** and **Silver** alternatives remain test-only palettes; they are not a runtime theme switcher.

## Typography

Manrope is bundled locally in regular, medium, semibold and bold weights; its OFL licence is included in [assets/licenses](app/src/main/assets/licenses/manrope-OFL.txt). Material typography roles map to the sp sizes and line heights above. The brand uses a semibold headline, device names use title-medium, promoted readings use display-small, context uses body-medium and freshness uses body-small. System font scaling remains enabled.

## Layout

The reference device is a portrait wall tablet with approximately 753 × 1204 dp of content space. Navigation stays above the scrolling grid: the app mark and name return Home, the header shows local time, and the next row contains Home, Domonap and the room picker.

Home starts with grouped breezers, climate controls, lights, curtains, then the vacuum and other devices. The curtain is full width at its chosen position. Home places compact cards (picture, small power disc, name, room and one value) in aligned rows of up to five, at least 144 dp wide each; wide cards and expanded groups take a whole row. Rooms use three independent columns of their own content heights with slightly smaller type; below 600 dp of effective width after font scaling, rooms use one column. Card titles sit on their own line under the picture and power row so narrow cards never break a word. Expanded lamps and breezers stay below their own summary.

Control cards use 16 dp content padding, 8 dp content gaps, a 48 dp device illustration and 64 dp touch targets. Short cards do not stretch to their neighbours. Reading and connection times remain internal.

Holding a card starts dragging it within its section, with edge scrolling and no separate edit mode. A green outlined slot shows its preview position while neighbouring cards slide aside. The dragged card follows the finger through graphics-layer translation. Neighbours use retargetable non-bouncy springs. Releasing commits the shown order and settles the floating card into its slot; cancellation settles it back into the original arrangement. The source stays mounted throughout the gesture, including while it is outside the viewport. Favourite and up/down alternatives remain available as accessibility actions on the card. Favourite membership and section orders persist in encrypted local preferences. Outages do not change favourites; every device remains available in its room.

## Elevation & Depth

Home uses flat tonal surfaces with a thin card outline, without decorative shadows. Device details appear over a scrim while the panel remains mounted. Details scroll when needed and occupy up to 94% of the panel height. Dropdowns and other Material components retain their native elevation and focus behaviour.

## Shapes

Cards share the tile radius. Power has a rounded square visible surface inside a larger touch target. Power is a small circle inside its 64 dp touch target. Sheets have rounded top corners. Horizontal range controls use a conventional round or oval knob over a continuous gradient rail. Oval is the selected implementation default; Round is the preview alternative.

## Components

Familiar utility actions use 26 dp pictograms inside 64 dp rounded-square targets: refresh, panel protection, Home and curtain endpoints. Device names, rooms, measurements and ambiguous modes retain text. Brightness uses a sun glyph beside its percentage. Icon actions keep full accessible names; busy refresh shows progress inside its button. Simple reading cards combine art and identity in one row, and group devices omit redundant normal-state words. Miniature device art uses only a small light-lime dot for a confirmed on state; power and connectivity glyphs do not overlay it. Bulbs have no dot: their lit illustration conveys power.

- **Air conditioner:** the room card shows the large target temperature and a horizontal temperature slider from advertised bounds and precision, plus power. Without advertised bounds, show the reading without inventing adjustment.
- **Curtain:** promoted neutral position, vendor-bounded slider and close/open actions using the actual minimum and maximum.
- **Lighting:** power and brightness adjustment when supported. Room light groups show one small labelled icon per lamp instead of a lit/total count. Each icon directly toggles its lamp and shows confirmed power, pending commands, unknown readings or errors. Group power and the header disclosure remain available; expanded dimmable lamps expose their own brightness slider. Icons retain 64 dp touch targets and wrap with font scaling. Colours, scenes and other advanced modes remain in details.
- **Breezer group:** one labelled hardware icon per unit shows confirmed power, unknown power or its own connection failure. Icons open individual details; the header disclosure expands full cards. The compact captions use 14 sp type with 18 sp line height and preserve 64 dp touch targets; cells grow and wrap with system font scaling. Individual errors do not colour the whole summary.
- **Recuperator:** power, climate readings and available speed controls. Home uses text-only speed buttons without a separate section title or repeated fan icons. Offline/device-error cards show the problem without offering unsupported speed adjustment.
- **Humidifier:** power, temperature on the left and humidity on the right. A chevron between the readings expands the text-only intensity controls from the advertised modes; they start collapsed. Directly connected Xiaomi units keep a target-humidity slider visible, with their verified 40–80% bounds; choosing a target selects the device’s native automatic humidity mode without changing power. The climate sensor uses the same two readings without visible measurement labels; accessibility retains their full names. Intensity buttons wrap with system font scaling. Details retain labelled readings and all available intensity modes. The same transparent bitmap fixes the body, lid, button, scale and position in both power states. Confirmed-on art adds only a theme-lime indicator and mist, without an on dot; unknown and failed states use the unlit base.
- **Power:** switch semantics, a 32 dp disc (30 dp on compact cards) with a 20 dp glyph inside a 64 dp touch target, pale-lime primary-container when confirmed on and neutral when off. Details pair the same disc with the action word, Включить or Выключить. Pending controls remain visibly disabled. A linked wall switch omits routine power words on its card; the power button carries that state.
- **Horizontal range control:** local draft, setting label and unit. Percent sliders on cards omit printed bounds; brightness pairs the label with the large current or draft value, showing a dash for an unknown reading. Details retain the printed vendor range. All controls use a conventional round or oval knob and a 64 dp touch area. The whole 16 dp rail has a continuous light-to-rich peach gradient over an 18 dp outlined bed; it has no selected-value fill, ticks or grip marks. The knob has a 1.5 dp outline. Oval is the default; Round is an alternative in the real Compose preview. Brightness and curtain opening retain their own labels and units; the colour scale applies to all sliders without relabelling them as temperatures. Cards have no plus/minus buttons. Device sheets keep optional steps using vendor precision as one tonal pill, minus and plus split by a hairline, at the end of the label row; the rail keeps its full width and each half keeps a 64 dp touch target.
- **Navigation and brand:** the app mark, lime Home action, Domonap shortcut and room menu. An unavailable Domonap app is disabled and explained. [PanelBrand](app/src/main/kotlin/ru/domovoy/panel/PanelBrand.kt) chooses the official light/dark mark by the app theme, independently of Android's night setting.
- **Details:** the same brand, full vendor name, current readings, verified capabilities and a dismiss action. System Back and outside tap dismiss; incoming calls close details and yield to Domonap.

**The Confirmed Command Rule.** Dragging previews a local draft and sends one command when the gesture finishes. Pending disables controls for that device, while other devices remain usable; group power waits for the affected group.

## Do's and Don'ts

- **Do** use on-surface for promoted numbers and light-to-rich peach gradients for range scales.
- **Do** retain the correct setting name and unit on every range control, including brightness and curtain opening.
- **Do** place working controls on room cards when the device advertises the capability and bounds; Home cards stay compact summaries.
- **Do** preserve vendor ranges, precision and units in sliders, steps and end actions.
- **Do** retain reading timestamps internally for state validation without printing time labels.
- **Do** keep wall touch targets at least 64 dp and allow text and rows to grow.
- **Do** use the app mark in the header and device sheets without tinting it.

- **Don't** colour promoted readings lime, lavender or peach.
- **Don't** add plus/minus controls to device cards; precise step controls remain in details.
- **Don't** draw an adjustment control that has no connected command.
- **Don't** present a local draft as a confirmed physical reading.
- **Don't** add an unlock, open or other write action to the Aqara lock.
- **Don't** cover, delay or suppress Domonap's incoming-call screen.
- **Don't** shrink live controls or hide state text to reproduce the shorter browser mock.
