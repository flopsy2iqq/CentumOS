# CentumOS

[Русский](README.ru.md)

CentumOS is Android for the OnePlus Nord N100 (`billie2`), a 2020 budget phone that official ROMs left behind.
*Centum* is Latin for one hundred. The goal is a phone that feels faster, lasts longer on a tired battery, and stays usable for a few more years.

> **Status: early work. There is nothing to install yet.** This repository builds the kernel, the settings, ten apps and a test image. None of them has run on a phone yet. The apps and the look were checked on an emulator.

## Plan

- LineageOS as the base system
- A kernel built from the LineageOS source for this exact phone
- Performance and battery settings that were measured on a real N100
- Google Play and Play services included in the image you build
- **Long Life**, a mode for phones with worn batteries, worn storage and damaged screens

## Settings

The settings of the phone, and more than a hundred that Android does not have: look, status bar, shade, lock screen, gestures, sound, battery, speed, ad blocking. You choose everything on the phone, there are no fixed presets.

- The first page shows the state of the phone and what is set where. The gear in the shade opens it.
- **The search** forgives slips and the wrong keyboard layout, and a setting can be changed right in the result.
- **Apps** on one page: size, last use, permissions, background. Several can be frozen at once.
- **Wi-Fi** that does not need the location switched on, **storage** as a hundred lines, **battery** with the current as a live curve.
- Every setting can be undone, and all of them can be saved to a file.
- Settings do nothing in the background. The few that use some battery say so and are off by default.
- **Charge limit** and a pause when the battery is hot
- **Damaged screen**: ignores touches in a cracked corner
- **What loads the phone**: who uses the processor and memory now, and who wears out the storage

More in [apps/centum](apps/centum/README.md).

## Apps

Ten small apps in one look take the place of those of LineageOS. None of them may use the network, none has ads or accounts, and most are smaller than a photo. The apps of LineageOS stay in the image, frozen, and come back with one tap.

| App | What it adds |
|---|---|
| Camera | Manual exposure and focus, RAW, a sum of pictures for the night, QR codes |
| Sound | Equalizer for the whole phone or for one pair of headphones |
| Recorder | Marks, cutting, lossless files, recording from the shade |
| Notes | Lists, drawings, pictures, locked notes, a widget |
| Clock | Alarms that are hard to miss, world clock, stopwatch, timers |
| Calculator | The answer while you type, units, history |
| Music | Gapless, lyrics, equal loudness, a queue that can be changed |
| Gallery | Editor, similar pictures, a page for tidying up |
| Files | Archives, text, PDF, what takes space, a bin |
| Calendar | Understands "dentist tomorrow at 15:30", works with the Google calendar |

## Home screen

Black pearl wallpapers computed by a script, thin line icons for about 250 apps, and a clock whose hundred lines show the battery.
The clock has four looks, the icons five looks and five shapes, and the system seven fonts. All of it can be changed on the phone.

## Kernel

It adds two things to the LineageOS kernel: the Binder part of the app freezer, and a switch that rests the battery while the phone runs from the cable.

| Input | Version |
|---|---|
| Source | [LineageOS/android_kernel_oneplus_sm4250](https://github.com/LineageOS/android_kernel_oneplus_sm4250), Linux 4.19.325 |
| Compiler | Android clang r536225 |

GitHub Actions builds it on every change. To build it yourself on x86-64 Linux, install the packages listed in [kernel.yml](.github/workflows/kernel.yml) and run:

```sh
bash kernel/build.sh work dist
```

The kernel, its device tree and its overlay only work together. `boot.py` puts the first two into the factory boot image and packs the third:

```sh
python install/boot.py make firmware/boot.img boot-centum.img kernel=dist/Image dtb=dist/dts/bengal.dtb
python install/boot.py dtbo dtbo-centum.img dist/dts/billie2-qrd-overlay.dtbo
```

## The system image

Google apps may not be passed on, so there is no finished image here. GitHub Actions builds a patch instead: only the blocks that the base image does not have. You download the base image from its author, and the patch turns it into CentumOS.

1. Take `centum-image-patch` from the latest run of the [Centum workflow](.github/workflows/centum-app.yml).
2. Download the base image named in [image/base.env](image/base.env), compare its checksum and unpack it with 7-Zip.
3. Put both together. This also signs the Centum apps with your own RSA 4096 key and needs Python, Java and Bash:

```sh
bash image/sign.sh base.img patch-folder key.pk8 cert.pem system.img
```

## Factory partitions

CentumOS uses the drivers of OxygenOS 11. This downloads them from the official update package and compares every partition with its checksum. It takes about 0.5 GB instead of the whole 2.5 GB:

```sh
python install/firmware.py get firmware
```

Instructions for the phone follow once all of this has run on a real N100.

## License

Scripts and documentation: [Apache License 2.0](LICENSE). Kernel patches in `kernel/patches`: GPL-2.0-only. Icons and fonts have their own licenses, see [CREDITS.md](CREDITS.md).

This repository contains no OnePlus firmware and no Google apps. CentumOS is not affiliated with OnePlus, Google or the LineageOS project.
