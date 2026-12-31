# CentumOS

[Русский](README.ru.md)

CentumOS is Android for the OnePlus Nord N100 (`billie2`), a 2020 budget phone that official ROMs left behind.
*Centum* is Latin for one hundred. The goal is a phone that feels faster, lasts longer on a tired battery, and stays usable for a few more years.

> **Status: early work. There is nothing to install yet.** Right now this repository only builds the kernel, and that kernel has not been tested on a phone.

## Plan

- LineageOS as the base system
- A kernel built from the LineageOS source for this exact phone
- Performance and battery settings that were measured on a real N100
- Google Play and Play services included in the image you build
- **Long Life**, a mode for phones with worn batteries, worn storage and damaged screens

## Kernel

| Input | Version |
|---|---|
| Source | [LineageOS/android_kernel_oneplus_sm4250](https://github.com/LineageOS/android_kernel_oneplus_sm4250), Linux 4.19.325 |
| Compiler | Android clang r536225 |

GitHub Actions builds it on every change. To build it yourself on x86-64 Linux, install the packages listed in [kernel.yml](.github/workflows/kernel.yml) and run:

```sh
bash kernel/build.sh work dist
```

## License

Scripts and documentation: [Apache License 2.0](LICENSE). Kernel patches in `kernel/patches`: GPL-2.0-only.

This repository contains no OnePlus firmware and no Google apps. CentumOS is not affiliated with OnePlus, Google or the LineageOS project.
