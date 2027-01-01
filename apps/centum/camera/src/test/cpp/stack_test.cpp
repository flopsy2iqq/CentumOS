// Draws a scene, spoils it with noise and a shaking hand, lets something move through it and compares the sum with the scene.
// Usage: stack_test <folder for pictures>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <random>
#include <string>

#include "../../main/cpp/stack.h"

namespace {

struct Picture {
    int w, h;
    std::vector<uint8_t> y, u, v;
    Picture(int w, int h) : w(w), h(h), y(static_cast<size_t>(w) * h), u(y.size() / 4), v(y.size() / 4) {}
    Plane planeY() const { return {y.data(), w, 1}; }
    Plane planeU() const { return {u.data(), w / 2, 1}; }
    Plane planeV() const { return {v.data(), w / 2, 1}; }
};

double scene(double x, double y) {
    double value = 60 + 70 * (x / 1600) + 25 * std::sin(y / 90);
    if (std::fmod(x + 4000, 200) < 100 && std::fmod(y + 4000, 160) < 12) value = 210;              // bars
    if (std::hypot(x - 1100, y - 420) < 190) value = 120 + 60 * std::sin(std::hypot(x - 1100, y - 420) / 4.0); // rings
    if (x > 150 && x < 620 && y > 650 && y < 1000) value = std::fmod(x + y, 24) < 12 ? 40 : 90;      // stripes
    if (y > 1050) value = 18 + 8 * std::sin(x / 7) * std::sin(y / 9);                                // dark ground
    return value;
}

Picture shoot(int w, int h, double dx, double dy, double noise, double ball, double light, std::mt19937& random, double turn = 0) {
    std::normal_distribution<double> grain(0, 1);
    Picture p(w, h);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        const double atX = x + dx - turn * (y - h / 2), atY = y + dy + turn * (x - w / 2);
        double value = scene(atX, atY);
        if (ball >= 0 && std::hypot(atX - ball, atY - 180) < 70) value = 235;
        p.y[static_cast<size_t>(y) * w + x] = static_cast<uint8_t>(std::clamp(value * light + noise * grain(random) + 0.5, 0.0, 255.0));
    }
    for (int y = 0; y < h / 2; y++) for (int x = 0; x < w / 2; x++) {
        const double at = 2 * x + dx - turn * (2 * y - h / 2);
        p.u[static_cast<size_t>(y) * w / 2 + x] = static_cast<uint8_t>(std::clamp(128 + 30 * std::sin(at / 200) + noise * grain(random) + 0.5, 0.0, 255.0));
        p.v[static_cast<size_t>(y) * w / 2 + x] = static_cast<uint8_t>(std::clamp(128 - 30 * std::sin(at / 200) + noise * grain(random) + 0.5, 0.0, 255.0));
    }
    return p;
}

double quality(const uint8_t* a, const uint8_t* b, int w, int x0, int y0, int x1, int y1) {
    double sum = 0;
    for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
        const double d = a[static_cast<size_t>(y) * w + x] - b[static_cast<size_t>(y) * w + x];
        sum += d * d;
    }
    return 10 * std::log10(255 * 255 / std::max(1e-9, sum / ((x1 - x0) * static_cast<double>(y1 - y0))));
}

void save(const std::string& path, const uint8_t* y, const uint8_t* vu, int w, int h) {
    std::ofstream file(path, std::ios::binary);
    file << "P6\n" << w << " " << h << "\n255\n";
    std::vector<char> row(static_cast<size_t>(w) * 3);
    for (int i = 0; i < h; i++) {
        for (int x = 0; x < w; x++) {
            const double l = y[static_cast<size_t>(i) * w + x];
            const size_t at = static_cast<size_t>(i / 2) * w + x / 2 * 2;
            const double cr = vu[at] - 128.0, cb = vu[at + 1] - 128.0;
            const double rgb[] = {l + 1.402 * cr, l - 0.344 * cb - 0.714 * cr, l + 1.772 * cb};
            for (int c = 0; c < 3; c++) row[static_cast<size_t>(x) * 3 + c] = static_cast<char>(static_cast<uint8_t>(std::clamp(rgb[c], 0.0, 255.0)));
        }
        file.write(row.data(), static_cast<std::streamsize>(row.size()));
    }
}

int failed = 0;
void expect(bool right, const char* what) {
    std::printf("%s: %s\n", right ? "ok" : "FAILED", what);
    if (!right) failed = 1;
}

std::vector<uint8_t> sum(const std::vector<Picture>& pictures, const Look& look) {
    Stack stack(pictures[0].w, pictures[0].h);
    for (const auto& p : pictures) stack.add(p.planeY(), p.planeU(), p.planeV());
    std::vector<uint8_t> out(pictures[0].y.size() * 3 / 2);
    stack.finish(look, out.data());
    return out;
}

} // namespace

int main(int, char** arguments) {
    const std::string folder = arguments[1];
    const int w = 1600, h = 1200;
    std::mt19937 random(7);
    std::uniform_real_distribution<double> hand(-26, 26);

    const Picture clean = shoot(w, h, 0, 0, 0, 300, 1, random);
    std::vector<Picture> series;
    for (int i = 0; i < 9; i++) series.push_back(shoot(w, h, i ? std::round(hand(random)) : 0, i ? std::round(hand(random)) : 0, 9, 300 + 45 * i, 1, random));
    const auto merged = sum(series, {});
    // The border is left out: the other pictures do not show it.
    const double before = quality(clean.y.data(), series[0].y.data(), w, 32, 300, w - 32, h - 32);
    const double after = quality(clean.y.data(), merged.data(), w, 32, 300, w - 32, h - 32);
    std::printf("still part: %.1f dB became %.1f dB\n", before, after);
    expect(after > before + 6.5, "nine pictures take most of the noise away");
    const double ball = quality(clean.y.data(), merged.data(), w, 32, 100, w - 32, 260);
    const double ballBefore = quality(clean.y.data(), series[0].y.data(), w, 32, 100, w - 32, 260);
    std::printf("moving part: %.1f dB became %.1f dB\n", ballBefore, ball);
    expect(ball > ballBefore + 2, "a moving thing leaves no trace");

    std::vector<uint8_t> mergedU(clean.u.size());
    for (size_t i = 0; i < mergedU.size(); i++) mergedU[i] = merged[clean.y.size() + 2 * i + 1];
    const double colour = quality(clean.u.data(), mergedU.data(), w / 2, 32, 32, w / 2 - 32, h / 2 - 32);
    const double colourBefore = quality(clean.u.data(), series[0].u.data(), w / 2, 32, 32, w / 2 - 32, h / 2 - 32);
    std::printf("colour: %.1f dB became %.1f dB\n", colourBefore, colour);
    expect(colour > colourBefore + 6.5, "colour gets clean and has no seams");

    // A hand also turns the phone and moves it by parts of a pixel.
    std::vector<Picture> real;
    for (int i = 0; i < 9; i++) real.push_back(shoot(w, h, i ? hand(random) : 0, i ? hand(random) : 0, 9, -1, 1, random, 0.002 * i));
    const auto soft = sum(real, {});
    const Picture still = shoot(w, h, 0, 0, 0, -1, 1, random);
    const double fine = quality(still.y.data(), soft.data(), w, 32, 32, w - 32, h - 32);
    std::printf("turns and parts of a pixel: %.1f dB\n", fine);
    expect(fine > before + 4, "turns and parts of a pixel do not spoil the picture");

    const auto one = sum({series[0]}, {});
    expect(std::equal(series[0].y.begin(), series[0].y.end(), one.begin()), "one picture stays as it is");

    std::vector<Picture> dark;
    for (int i = 0; i < 12; i++) dark.push_back(shoot(w, h, i ? hand(random) : 0, i ? hand(random) : 0, 5, -1, 0.3, random));
    const auto night = sum(dark, {1, 5, 1.1f, 0.5f});
    double brightness = 0, source = 0;
    for (size_t i = 0; i < clean.y.size(); i++) brightness += night[i], source += dark[0].y[i];
    brightness /= static_cast<double>(clean.y.size());
    source /= static_cast<double>(clean.y.size());
    std::printf("dark scene: brightness %.0f became %.0f\n", source, brightness);
    expect(brightness > source * 1.6 && brightness < 140, "a dark scene becomes bright, but not grey");

    std::vector<uint8_t> vu(series[0].y.size() / 2);
    auto interleave = [&](const Picture& p) { for (size_t i = 0; i < p.u.size(); i++) vu[2 * i] = p.v[i], vu[2 * i + 1] = p.u[i]; return vu.data(); };
    save(folder + "/stack-1-one.ppm", series[0].y.data(), interleave(series[0]), w, h);
    save(folder + "/stack-2-nine.ppm", merged.data(), merged.data() + w * h, w, h);
    save(folder + "/stack-3-dark-one.ppm", dark[0].y.data(), interleave(dark[0]), w, h);
    save(folder + "/stack-4-dark-sum.ppm", night.data(), night.data() + w * h, w, h);

    const Picture a = shoot(4160, 3120, 0, 0, 6, -1, 1, random), b = shoot(4160, 3120, 11, -7, 6, -1, 1, random);
    Stack big(a.w, a.h);
    big.add(a.planeY(), a.planeU(), a.planeV());
    const auto start = std::chrono::steady_clock::now();
    for (int i = 0; i < 4; i++) big.add(b.planeY(), b.planeU(), b.planeV());
    const auto middle = std::chrono::steady_clock::now();
    std::vector<uint8_t> out(a.y.size() * 3 / 2);
    big.finish({1.6f, 1.6f, 1.1f, 0.5f}, out.data());
    const auto end = std::chrono::steady_clock::now();
    using ms = std::chrono::duration<double, std::milli>;
    std::printf("13 megapixels on this computer: %.0f ms for a picture, %.0f ms at the end\n", ms(middle - start).count() / 4, ms(end - middle).count());
    return failed;
}
