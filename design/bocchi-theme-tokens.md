# Bocchi theme tokens (from the UI mockups)

Source: `design/Bocchi-UI.zip` -> `pkg/screens/Appearance.html`.

## Themes

Each theme is a full-bleed background gradient plus one accent. Surface layers are neutral
steps over the theme's base so content stays readable in every theme.

| Theme | Gradient start | Gradient end | Accent |
|---|---|---|---|
| Cyberpunk | `#0D0221` | `#FF2A6D` | `#FCEE0A` |
| Monochrome | `#111111` | `#8A8A8A` | `#FFFFFF` |
| Aurora | `#07142B` | `#8A5CFF` | `#FFB84D` |
| Retro Analog | `#2B1D12` | `#C4552B` | `#E8A33D` |
| AMOLED Neon | `#000000` | `#FF00E5` | `#00F0FF` |
| Dreamy Pastel | `#FFF4FA` | `#B7C8FF` | `#FFB7D5` |
| Editorial | `#F6F1E7` | `#1A1A1A` | `#E4372A` |
| Liquid Glass | `#2A1A66` | `#FF5E62` | `#4C8DFF` |

Dark themes (Cyberpunk, Monochrome, Aurora, Retro Analog, AMOLED Neon, Liquid Glass) use white
text and `#A8A8A8` secondary text. Light themes (Dreamy Pastel, Editorial) use near-black text.

## Type scale

| Role | Size | Weight | Tracking |
|---|---|---|---|
| Screen title | 26sp | 700 | 0 |
| Section label (uppercase) | 12sp | 600 | 1.5sp |
| Body | 15sp | 400 | 0 |
| Caption | 12.5sp | 500 | 0 |
| Theme card label | 10.5sp | 600 | 0 |

Font in the mockups: platform sans (`Segoe UI`, `Roboto`). In Compose: system default, or a
variable grotesque if you ship one.

## Shape and spacing

- Cards and theme tiles: 14dp radius
- Sheets and dialogs: 24dp radius
- Buttons: full pill
- Screen padding: 20dp horizontal, 12dp gaps between blocks

## Applying it

`BocchiTokens.kt` in this folder holds the same values as Kotlin data. Wiring: map each token
set onto the app's existing theme object (colors, typography, shapes) and drive it from the
Appearance screen's theme grid.
