# UI design guidelines

Use this design direction for all future UI additions and changes in this codebase unless the user explicitly requests a different design. This self-contained guide follows the personal neutral-app-design skill. The reference screenshots capture the intended design, while the expense tracker implementation is an incomplete interpretation.

## Visual system

| Token | Light | Dark |
| --- | --- | --- |
| Page | #F4F4F2 | #0B0B0C |
| Card and sheet | #FFFFFF | #161618 |
| Secondary control | #ECECEA | #232326 |
| Divider | #E6E6E3 | #242427 |
| Primary text | #141414 | #F1F1EF |
| Secondary text | #5F5F5B | #A3A39F |
| Muted bar | #C8C8C4 | #4A4A4E |

Use primary text as the primary button fill, with page-colored button text. Reserve amber, red, and green for meaningful status indicators. Use subtle amber surfaces for items needing review. Charts primarily use monochrome values. Preserve readable contrast in both themes.

Use Noto Sans when available, or the platform sans-serif. Page titles are about 28sp, semibold, with compact line height. Body and row titles are 14–16sp. Supporting text is 12–13sp. Large summary amounts are approximately 40sp with tabular numerals, a smaller currency prefix and decimal portion. Section labels use sentence case and muted text.

## Layout and components

- Mobile pages have approximately 20dp horizontal gutters and 20–24dp between sections. Adapt widths responsively and respect safe areas.
- Cards have 20–24dp corner radii and 16–20dp internal padding. Use clean flat surfaces and fine dividers.
- Related rows form one rounded group. Only the group's outside corners are rounded, with thin full-width separators between rows.
- Primary and secondary actions use compact pill buttons. Segmented controls sit on a muted rounded track with a raised-looking active surface. Maintain platform-appropriate touch targets.
- Top-level mobile destinations use a persistent bottom bar with clear icons, accessible labels and a subtle pill behind the selected icon. Detail pages use a back arrow and compact title. Preserve sensible back navigation and tab state.
- Spending summaries lead with a muted label and prominent amount, followed by a three-column secondary metric row and a divider above the total.
- Category rows put the name left and amount right, with a thin proportional bar and compact count or percentage beneath. Use meaningful scales, handle zero and negative values, and label the scale when needed.
- Month rows include a two-tone spending bar, transaction count, and subdued status text with colored dots. Scale bars consistently across the comparison group.
- Transaction rows place time in a narrow leading column, merchant and one-line secondary metadata in the center, and a right-aligned amount. Group rows by day, with date and daily total above each group.
- Vendor lists use a short introduction, counted segmented filters, a rounded search field and a grouped list with totals aligned right. Guessed status is a small amber badge.
- Settings use grouped sections. The reference includes a System/Light/Dark selector, a backup-folder card and sender toggles. Implement applicable controls with real persistence and actions.
- Transaction collection sheets have broad rounded top corners, a drag handle, title and context, an explicit close control, and grouped rows on page-colored inset surfaces.

## Reference and verification

The numbered PNG files in the personal neutral-app-design skill references/ directory preserve the user's original screenshots. Read the relevant images when reproducing a component. Images 01–06 show the principal light screens, 07–08 show collection sheets, and 09–11 show dark categories, spending and settings.

Match the screen structure, information hierarchy, spacing, grouping, and interaction states as well as the palette. Inspect actual rendered screens at comparable sizes, including a populated state and relevant empty or long-content states. Compare light and dark variants when both are in scope. Keep functional data and existing product behavior wired through the redesigned UI. Report any unimplemented or visually unverified portions accurately.

## Implementation in this project

- Reuse shared tokens in ui/theme/Theme.kt and controls in ui/components/Basics.kt.
- Use Spending, Categories, Vendors and Settings as main destinations, with details inside their parent flows.
- Preserve functional imports, filtering, categorisation, verification and data management during visual changes.
- Derive totals, counts and chart proportions from real app data. Screenshot values are examples.
- Support system insets, font scaling, accessible labels and at least 48dp touch targets.
- Build and visually inspect affected screens before reporting UI work complete. Record remaining differences.

