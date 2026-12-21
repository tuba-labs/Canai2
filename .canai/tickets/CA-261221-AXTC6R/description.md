## Objective

Give each board a recognizable visual identity through a choice of ten distinct, named color themes. Make boards easier to distinguish while maintaining a coherent and readable interface.

## Requirements

- Replace the existing **Board background** color picker and **Use theme default** checkbox under **Board settings → Appearance** with a named theme selector.
- Provide exactly ten coordinated color palettes with playful, generic names in the style of Happy, Mysterious, Double Horse, Monkeywrench and Incognito.
- Coordinate backgrounds, lanes, cards, controls and accents within each theme.
- Save the selected theme independently for each board through the existing appearance settings.
- Preserve tab image upload, preview and removal functionality independently of theme selection.
- Preserve the meaning and visibility of ticket colors, workflow statuses, warnings and errors.
- Follow the repository's UI design guidance and existing settings layout conventions.

## Existing behavior

Board appearance currently stores a custom background color alongside the tab image. The custom color applies behind the board lanes. Light and dark mode are controlled separately through a browser preference. The existing stylesheet provides shared color variables that can support coordinated palettes.

## Open questions

1. **Which ten names and palettes should be used?** Should the previously discussed collection be adopted, or should any names or colors change?
   - Happy — sunshine yellow, cream and amber
   - Mysterious — lavender, violet and plum
   - Double Horse — sand, saddle brown and burgundy
   - Monkeywrench — steel gray, gunmetal and orange
   - Incognito — graphite, charcoal and silver
   - High Tide — seafoam, turquoise and teal
   - Bubblegum — pink, raspberry and rose
   - Paper Plane — sky blue, white and cobalt
   - Firefly — lime, moss and olive
   - Home Base — the existing Canai sage and pine green palette as the default
2. **Where should the selected theme apply?** Should it cover only the main board view or extend to ticket pages, investigations and board settings belonging to that board?
3. **How should themes interact with light and dark mode?** Should every theme have paired light and dark variants that follow the existing browser preference, or should each theme have a fixed brightness?
4. **How should existing custom backgrounds be handled?** Should previously saved colors remain visible until someone explicitly selects a theme, or should existing boards immediately adopt the default theme?