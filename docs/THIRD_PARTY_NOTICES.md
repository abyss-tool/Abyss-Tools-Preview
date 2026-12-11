# Third-Party Notices

Abyss Tools contains Kotlin ports of format-decoding algorithms from the following MIT-licensed projects.

## mpkg-convert

- Project: https://github.com/piaomiaozhishang/mpkg-convert
- Copyright (c) 2026 缥缈之上
- Used for: PKG container reference, Wallpaper Engine TEX decoding, DXT/ETC2/LZ4 helpers and image-candidate ranking.

## RePKG

- Project: https://github.com/notscuffed/repkg
- Copyright (c) 2019 notscuffed
- Used for: TEX format reference and the MIT-licensed DXT decompressor lineage (originally Xalcon @ mmowned.com, based on LibSquish).

## MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

---

## Rajdhani（SIL Open Font License 1.1）

Abyss Tools contains a Latin-subset build of the Rajdhani font family used by
the Neon City (Cyberpunk) theme (`ARC-014`), distributed under the SIL Open
Font License 1.1.

- Project: https://github.com/google/fonts/tree/main/ofl/rajdhani
- Copyright (c) 2014 Indian Type Foundry (contact: itf@indiantypefoundry.com)
- Used for: Latin glyph & digit rendering of the optional Cyberpunk theme
  (static weights Regular / SemiBold / Bold, subset to Basic Latin, Latin-1,
  Latin Extended-A, common punctuation and arrows; ~60KB per weight, under
  `core/designsystem/src/main/res/font/`). Subsetting is explicitly permitted
  by OFL 1.1 §1 ("modification"), CJK glyphs fall back to platform fonts.
- License: SIL Open Font License 1.1 — https://openfontlicense.org/open-font-license-official-faq/

Permission is hereby granted, free of charge, to any person obtaining a copy
of the fonts licensable under the SIL Open Font License 1.1 (the "Fonts") to
use, study, copy, merge, embed, modify, redistribute, and sell modified or
unmodified copies of the Fonts, subject to the following conditions: (1)
neither the Fonts nor any derivative works may be sold or distributed under
any other name, with "Reserved Font Name" restrictions honored; (2) the
complete license text accompanies any redistribution of the Fonts or
derivative works; (3) copyright notices and the complete license text are
preserved in all copies or substantial portions of the Fonts. THE FONTS ARE
PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED. The full
SIL Open Font License 1.1 text is available at
https://openfontlicense.org/license/ and at the source repository above.
