The easiest way to set this is JukeANator's Settings screen (Song Player tab, player type `winamp`): 'Smile Curve' is the default preset. JukeANator writes the values to `winamp.ini` itself, so do not edit the file by hand while it controls Winamp. The rest of this page explains the values.

Here's a solid starting point for a smile curve on Winamp's 10 bands:

| Band | Setting |
|---|---|
| **Preamp** | **-6 dB** |
| 70 Hz | +6 |
| 180 Hz | +4 |
| 320 Hz | +1 |
| 600 Hz | -1 |
| 1 kHz | -2 |
| 3 kHz | -1 |
| 6 kHz | +2 |
| 12 kHz | +4 |
| 14 kHz | +5 |
| 16 kHz | +5 |

**Lower the preamp.** Boosting bands can push loud modern tracks into clipping, which sounds like harsh, crackly distortion. A good rule is to drop the preamp by about as much as your biggest boost, then make up the volume at your amp or speakers.

**Adjust by ear from there:**
- **Boomy or muddy:** lower 180 Hz first, then 320 Hz. Leave 70 Hz up, since that's where the punch is.
- **Vocals buried:** bring 1 kHz and 3 kHz back to 0.
- **Harsh or hissy "S" sounds:** lower 6 kHz first, then 12 kHz.
- **Small speakers:** keep 70 Hz around +2 or +3. They can't reproduce much down there, so a big boost mostly adds distortion.

The smile curve works best at low to moderate volume, because our ears are less sensitive to bass and treble when music is quiet. At party volume, cut the boosts roughly in half or it can get boomy and fatiguing.

Make sure **ON** is lit, then use **Presets > Save** to keep the curve. In your screenshot **AUTO** is also lit, which loads a saved per-song preset when one exists. Turn it off if you want this curve to stay put for everything.

The live equalizer settings are in **`winamp.ini`**. Paste this into the File Explorer address bar to find it:

```
%APPDATA%\Winamp
```

Older or portable installs may keep it in the program folder instead, usually `C:\Program Files (x86)\Winamp`.

**To edit it:**
1. Close Winamp completely, because it rewrites the file on exit and would undo your changes.
2. Make a backup copy of `winamp.ini`.
3. Find these keys in the `[Winamp]` section and set them to:

```ini
use_eq=1
autoload_eq=0
preamp=47
eq_data=16,21,29,34,37,34,26,21,18,18
```

The file doesn't use dB. Each slider is a number from 0 to 63, and **the scale is upside down**: 0 is +12 dB, about 31 is 0 dB, and 63 is -12 dB. For other values:

`value ≈ 31.5 - (dB × 2.625)`

The values above are the smile curve I gave you, in order from 70 Hz to 16 kHz.

These key names are the same in Winamp 5.05 and 5.63. The scale was confirmed on Winamp 5.63.

**Preset files:** the same folder also holds `winamp.q1`, your named presets, and `winamp.q2`, the per-song ones that AUTO loads. Both are binary, so don't edit them in Notepad. Once the curve is loaded, save it from the **Presets** button so you have a named copy.