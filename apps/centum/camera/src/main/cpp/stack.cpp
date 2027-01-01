#include "stack.h"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <thread>

namespace {

constexpr int TILE = 64;    // side of a tile that moves as a whole
constexpr int FULL = 16;    // weight of a sample that surely shows the same thing

// Splits rows between all cores.
void parallel(int rows, const std::function<void(int, int)>& work) {
    int threads = std::clamp(static_cast<int>(std::thread::hardware_concurrency()), 1, 8);
    threads = std::min(threads, std::max(1, rows));
    std::vector<std::thread> pool;
    for (int i = 1; i < threads; i++) pool.emplace_back(work, rows * i / threads, rows * (i + 1) / threads);
    work(0, rows / threads);
    for (auto& thread : pool) thread.join();
}

// Averages blocks of 4 by 4.
std::vector<uint8_t> shrink(const std::vector<uint8_t>& from, int w, int toW, int toH) {
    std::vector<uint8_t> to(static_cast<size_t>(toW) * toH);
    parallel(toH, [&](int begin, int end) {
        for (int y = begin; y < end; y++) {
            const uint8_t* a = &from[static_cast<size_t>(y) * 4 * w];
            const uint8_t *b = a + w, *c = b + w, *d = c + w;
            uint8_t* row = &to[static_cast<size_t>(y) * toW];
            for (int x = 0; x < toW; x++) {
                int sum = 0;
                for (int i = 4 * x; i < 4 * x + 4; i++) sum += a[i] + b[i] + c[i] + d[i];
                row[x] = static_cast<uint8_t>((sum + 8) >> 4);
            }
        }
    });
    return to;
}

// Sum of differences between two blocks. Every rowStep-th row counts.
uint32_t difference(const uint8_t* a, const uint8_t* b, int stride, int width, int height, int rowStep) {
    uint32_t sum = 0;
    for (int y = 0; y < height; y += rowStep) {
        const uint8_t* p = a + static_cast<ptrdiff_t>(y) * stride;
        const uint8_t* q = b + static_cast<ptrdiff_t>(y) * stride;
        uint32_t row = 0;
        for (int x = 0; x < width; x++) row += static_cast<uint32_t>(std::abs(p[x] - q[x]));
        sum += row;
    }
    return sum;
}

// Mean over a square of side 2 * radius + 1. The square shrinks at the borders.
std::vector<float> blur(const std::vector<float>& from, int w, int h, int radius) {
    std::vector<float> rows(from.size()), to(from.size());
    parallel(h, [&](int begin, int end) {
        for (int y = begin; y < end; y++) {
            const float* in = &from[static_cast<size_t>(y) * w];
            float* out = &rows[static_cast<size_t>(y) * w];
            double sum = 0;
            for (int x = 0; x < std::min(radius, w); x++) sum += in[x];
            for (int x = 0; x < w; x++) {
                if (x + radius < w) sum += in[x + radius];
                if (x - radius - 1 >= 0) sum -= in[x - radius - 1];
                out[x] = static_cast<float>(sum / (std::min(w - 1, x + radius) - std::max(0, x - radius) + 1));
            }
        }
    });
    parallel(w, [&](int begin, int end) {
        for (int x = begin; x < end; x++) {
            double sum = 0;
            for (int y = 0; y < std::min(radius, h); y++) sum += rows[static_cast<size_t>(y) * w + x];
            for (int y = 0; y < h; y++) {
                if (y + radius < h) sum += rows[static_cast<size_t>(y + radius) * w + x];
                if (y - radius - 1 >= 0) sum -= rows[static_cast<size_t>(y - radius - 1) * w + x];
                to[static_cast<size_t>(y) * w + x] = static_cast<float>(sum / (std::min(h - 1, y + radius) - std::max(0, y - radius) + 1));
            }
        }
    });
    return to;
}

} // namespace

Stack::Stack(int width, int height)
    : w(width), h(height), qw(w / 4), qh(h / 4), sw(qw / 4), sh(qh / 4),
      gridW((w + TILE - 1) / TILE), gridH((h + TILE - 1) / TILE) {}

double Stack::sharpness(const Plane& y, int width, int height) {
    // The middle is enough, and it is where the subject usually is.
    const int left = width / 4, right = width * 3 / 4, top = height / 4, bottom = height * 3 / 4;
    double sum = 0;
    long samples = 0;
    for (int row = top; row < bottom; row += 4) {
        const uint8_t* p = y.data + static_cast<ptrdiff_t>(row) * y.stride;
        long line = 0;
        for (int x = left; x < right; x++) {
            // Two samples apart, so that noise counts less than edges.
            const int d = p[(x + 2) * y.step] - p[x * y.step];
            line += d * d;
        }
        sum += static_cast<double>(line);
        samples += right - left;
    }
    return samples ? sum / static_cast<double>(samples) : 0;
}

void Stack::load(Frame& frame, const Plane& y, const Plane& u, const Plane& v) const {
    frame.y.resize(static_cast<size_t>(w) * h);
    frame.vu.resize(static_cast<size_t>(w) * h / 2);
    parallel(h / 2, [&](int begin, int end) {
        for (int row = begin * 2; row < end * 2; row++) {
            const uint8_t* from = y.data + static_cast<ptrdiff_t>(row) * y.stride;
            uint8_t* to = &frame.y[static_cast<size_t>(row) * w];
            if (y.step == 1) std::memcpy(to, from, static_cast<size_t>(w));
            else for (int x = 0; x < w; x++) to[x] = from[x * y.step];
        }
        for (int row = begin; row < end; row++) {
            const uint8_t* fromU = u.data + static_cast<ptrdiff_t>(row) * u.stride;
            const uint8_t* fromV = v.data + static_cast<ptrdiff_t>(row) * v.stride;
            uint8_t* to = &frame.vu[static_cast<size_t>(row) * w];
            for (int x = 0; x < w / 2; x++) {
                to[2 * x] = fromV[x * v.step];
                to[2 * x + 1] = fromU[x * u.step];
            }
        }
    });
    frame.quarter = shrink(frame.y, w, qw, qh);
    frame.sixteenth = shrink(frame.quarter, qw, sw, sh);
}

std::vector<Stack::Move> Stack::align(const Frame& other) const {
    // From coarse to fine: first large tiles of the picture at 1/16, then tiles at 1/4, then the full size.
    constexpr int COARSE = 16, REACH = 8;
    const int coarseW = std::max(1, sw / COARSE), coarseH = std::max(1, sh / COARSE);
    std::vector<Move> coarse(static_cast<size_t>(coarseW) * coarseH);
    auto search = [](const uint8_t* a, const uint8_t* b, int width, int height, int x, int y, int side, int rowStep, Move from, int reach) {
        Move best = from;
        uint64_t least = UINT64_MAX;
        for (int dy = from.y - reach; dy <= from.y + reach; dy++) {
            if (y + dy < 0 || y + dy + side > height) continue;
            for (int dx = from.x - reach; dx <= from.x + reach; dx++) {
                if (x + dx < 0 || x + dx + side > width) continue;
                const uint64_t sum = difference(a + static_cast<ptrdiff_t>(y) * width + x,
                    b + static_cast<ptrdiff_t>(y + dy) * width + x + dx, width, side, side, rowStep);
                // A plain wall fits everywhere. Then the smallest move wins.
                const uint64_t cost = sum * 8 + static_cast<uint64_t>(std::abs(dx - from.x) + std::abs(dy - from.y)) * side * side / rowStep;
                if (cost < least) {
                    least = cost;
                    best = {dx, dy};
                }
            }
        }
        return best;
    };
    const int coarseSide = std::min({COARSE, sw, sh});
    parallel(coarseH, [&](int begin, int end) {
        for (int ty = begin; ty < end; ty++) for (int tx = 0; tx < coarseW; tx++) {
            const int x = std::min(tx * COARSE, sw - coarseSide), y = std::min(ty * COARSE, sh - coarseSide);
            coarse[static_cast<size_t>(ty) * coarseW + tx] = search(first.sixteenth.data(), other.sixteenth.data(), sw, sh, x, y, coarseSide, 1, {0, 0}, REACH);
        }
    });

    std::vector<Move> moves(static_cast<size_t>(gridW) * gridH);
    std::vector<uint32_t> misfit(moves.size());
    std::vector<uint8_t> busy(moves.size());
    const int side = std::min({24, qw, qh}), fullSide = std::min({TILE, w, h});
    auto left = [&](int tx) { return std::clamp(tx * TILE / 4 - 4, 0, qw - side); };
    auto top = [&](int ty) { return std::clamp(ty * TILE / 4 - 4, 0, qh - side); };
    parallel(gridH, [&](int begin, int end) {
        for (int ty = begin; ty < end; ty++) for (int tx = 0; tx < gridW; tx++) {
            const int x = left(tx), y = top(ty);
            // The nearest large tiles make proposals. This keeps the border between two motions sharp.
            const int cx = std::clamp((x + side / 2) / (COARSE * 4), 0, coarseW - 1), cy = std::clamp((y + side / 2) / (COARSE * 4), 0, coarseH - 1);
            Move start{0, 0};
            uint32_t least = UINT32_MAX;
            for (int ny = std::max(0, cy - 1); ny <= std::min(coarseH - 1, cy + 1); ny++)
                for (int nx = std::max(0, cx - 1); nx <= std::min(coarseW - 1, cx + 1); nx++) {
                    Move m = coarse[static_cast<size_t>(ny) * coarseW + nx];
                    m = {std::clamp(m.x * 4, -x, qw - side - x), std::clamp(m.y * 4, -y, qh - side - y)};
                    const uint32_t sum = difference(&first.quarter[static_cast<size_t>(y) * qw + x],
                        &other.quarter[static_cast<size_t>(y + m.y) * qw + x + m.x], qw, side, side, 1);
                    if (sum < least) {
                        least = sum;
                        start = m;
                    }
                }
            const Move best = search(first.quarter.data(), other.quarter.data(), qw, qh, x, y, side, 1, start, 4);
            const size_t tile = static_cast<size_t>(ty) * gridW + tx;
            const uint8_t* block = &first.quarter[static_cast<size_t>(y) * qw + x];
            moves[tile] = best;
            misfit[tile] = difference(block, &other.quarter[static_cast<size_t>(y + best.y) * qw + x + best.x], qw, side, side, 1);
            // Without edges in both directions a tile cannot tell where it moved.
            const uint32_t across = difference(block, block + 2, qw, side - 2, side, 1), down = difference(block, block + 2 * qw, qw, side, side - 2, 1);
            busy[tile] = std::min(across, down) > static_cast<uint32_t>(side * side * 5);
        }
    });
    const Hand hand = follow(moves, busy);
    parallel(gridH, [&](int begin, int end) {
        for (int ty = begin; ty < end; ty++) for (int tx = 0; tx < gridW; tx++) {
            const int x = left(tx), y = top(ty);
            const size_t tile = static_cast<size_t>(ty) * gridW + tx;
            // The movement of the hand explains most tiles. Only a tile that clearly went elsewhere keeps its own way.
            const auto [handX, handY] = hand.at(static_cast<float>(x) + static_cast<float>(side) / 2, static_cast<float>(y) + static_cast<float>(side) / 2);
            const Move guess{std::clamp(static_cast<int>(std::lround(handX)), -x, qw - side - x), std::clamp(static_cast<int>(std::lround(handY)), -y, qh - side - y)};
            const uint32_t sum = difference(&first.quarter[static_cast<size_t>(y) * qw + x],
                &other.quarter[static_cast<size_t>(y + guess.y) * qw + x + guess.x], qw, side, side, 1);
            const bool same = sum <= misfit[tile] + misfit[tile] / 8 + static_cast<uint32_t>(side * side) || !sameColour(other, tx, ty, moves[tile]);
            const Move start = same ? Move{static_cast<int>(std::lround(handX * 4)), static_cast<int>(std::lround(handY * 4))}
                                    : Move{moves[tile].x * 4, moves[tile].y * 4};
            const int fx = std::min(tx * TILE, w - fullSide), fy = std::min(ty * TILE, h - fullSide);
            moves[tile] = search(first.y.data(), other.y.data(), w, h, fx, fy, fullSide, 2, start, 3);
        }
    });
    return moves;
}

// Finds one shift, turn and zoom that fits most tiles. Tiles that move on their own count less with every round.
Stack::Hand Stack::follow(const std::vector<Move>& moves, const std::vector<uint8_t>& busy) const {
    Hand hand;
    hand.centreX = static_cast<float>(qw) / 2;
    hand.centreY = static_cast<float>(qh) / 2;
    std::vector<int> xs, ys;
    for (size_t i = 0; i < moves.size(); i++) if (busy[i]) {
        xs.push_back(moves[i].x);
        ys.push_back(moves[i].y);
    }
    if (xs.size() < 6) {
        xs.clear();
        ys.clear();
        for (const Move& m : moves) {
            xs.push_back(m.x);
            ys.push_back(m.y);
        }
    }
    const auto middle = static_cast<ptrdiff_t>(xs.size() / 2);
    std::nth_element(xs.begin(), xs.begin() + middle, xs.end());
    std::nth_element(ys.begin(), ys.begin() + middle, ys.end());
    hand.x = static_cast<float>(xs[static_cast<size_t>(middle)]);
    hand.y = static_cast<float>(ys[static_cast<size_t>(middle)]);
    if (xs.size() < 12) return hand;
    for (int round = 0; round < 8; round++) {
        // Least squares for x = shiftX + zoom * px - turn * py, y = shiftY + zoom * py + turn * px.
        double n = 0, sx = 0, sy = 0, sr = 0, mx = 0, my = 0, along = 0, round2 = 0;
        for (int ty = 0; ty < gridH; ty++) for (int tx = 0; tx < gridW; tx++) {
            const size_t tile = static_cast<size_t>(ty) * gridW + tx;
            if (!busy[tile]) continue;
            const float atX = static_cast<float>(tx * TILE + TILE / 2) / 4, atY = static_cast<float>(ty * TILE + TILE / 2) / 4;
            const auto [x, y] = hand.at(atX, atY);
            const double px = atX - hand.centreX, py = atY - hand.centreY;
            const double off = std::hypot(static_cast<double>(moves[tile].x) - x, static_cast<double>(moves[tile].y) - y);
            const double weight = 1 / (1 + off * off);
            n += weight;
            sx += weight * px;
            sy += weight * py;
            sr += weight * (px * px + py * py);
            mx += weight * moves[tile].x;
            my += weight * moves[tile].y;
            along += weight * (px * moves[tile].x + py * moves[tile].y);
            round2 += weight * (px * moves[tile].y - py * moves[tile].x);
        }
        if (n < 1) break;
        const double spread = sr - (sx * sx + sy * sy) / n;
        if (spread < 1) break;
        const double zoom = (along - (sx * mx + sy * my) / n) / spread, turn = (round2 - (sx * my - sy * mx) / n) / spread;
        hand.zoom = static_cast<float>(zoom);
        hand.turn = static_cast<float>(turn);
        hand.x = static_cast<float>((mx - zoom * sx + turn * sy) / n);
        hand.y = static_cast<float>((my - zoom * sy - turn * sx) / n);
    }
    return hand;
}

// A pattern such as a fence fits in several places. The mean colour of the tile tells them apart.
bool Stack::sameColour(const Frame& other, int tx, int ty, Move quarter) const {
    const int x = tx * TILE / 2, y = ty * TILE / 2, side = TILE / 2, dx = quarter.x * 2, dy = quarter.y * 2;
    int v = 0, u = 0, samples = 0;
    for (int row = std::max({0, y, -dy}); row < std::min({h / 2, y + side, h / 2 - dy}); row++) {
        const uint8_t* mine = &first.vu[static_cast<size_t>(row) * w];
        const uint8_t* theirs = &other.vu[static_cast<size_t>(row + dy) * w];
        for (int at = std::max({0, x, -dx}); at < std::min({w / 2, x + side, w / 2 - dx}); at++) {
            v += mine[2 * at] - theirs[2 * (at + dx)];
            u += mine[2 * at + 1] - theirs[2 * (at + dx) + 1];
            samples++;
        }
    }
    return std::abs(v) <= samples * 3 / 2 && std::abs(u) <= samples * 3 / 2;
}

// The usual difference between two pictures, for a sum of 3 by 3 samples. Most of the scene stands still, so the middle
// value is noise and not motion.
int Stack::noise(const Frame& other, const std::vector<Move>& moves) const {
    std::vector<int> found;
    for (int y = 8; y < h - 8; y += 16) for (int x = 8; x < w - 8; x += 16) {
        const Move m = moves[static_cast<size_t>(y / TILE) * gridW + x / TILE];
        if (x + m.x < 1 || x + m.x > w - 2 || y + m.y < 1 || y + m.y > h - 2) continue;
        int d = 0;
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++)
            d += first.y[static_cast<size_t>(y + i) * w + x + j] - other.y[static_cast<size_t>(y + m.y + i) * w + x + m.x + j];
        found.push_back(std::abs(d));
    }
    if (found.empty()) return 4;
    std::nth_element(found.begin(), found.begin() + static_cast<ptrdiff_t>(found.size() / 2), found.end());
    return std::max(4, static_cast<int>(static_cast<float>(found[found.size() / 2]) / 0.6745f));
}

void Stack::merge(const Frame& other, const std::vector<Move>& moves, int noise) {
    const int near = noise * 3 / 2, far = noise * 4;
    const int slope = (FULL << 12) / (far - near);
    parallel(gridH, [&](int begin, int end) {
        uint8_t a[(TILE + 2) * (TILE + 2)], b[(TILE + 2) * (TILE + 2)];
        int16_t columns[TILE + 2];
        uint8_t weights[TILE * TILE];
        for (int ty = begin; ty < end; ty++) for (int tx = 0; tx < gridW; tx++) {
            const Move m = moves[static_cast<size_t>(ty) * gridW + tx];
            const int x0 = tx * TILE, y0 = ty * TILE, tw = std::min(TILE, w - x0), th = std::min(TILE, h - y0);
            // Both tiles with a margin of one sample. Outside the picture the border repeats.
            constexpr int SIDE = TILE + 2;
            auto cut = [&](const std::vector<uint8_t>& from, int left, int top, uint8_t* to) {
                for (int y = 0; y < th + 2; y++) {
                    const uint8_t* row = &from[static_cast<size_t>(std::clamp(top + y, 0, h - 1)) * w];
                    if (left >= 0 && left + tw + 2 <= w) std::memcpy(to + y * SIDE, row + left, static_cast<size_t>(tw) + 2);
                    else for (int x = 0; x < tw + 2; x++) to[y * SIDE + x] = row[std::clamp(left + x, 0, w - 1)];
                }
            };
            cut(first.y, x0 - 1, y0 - 1, a);
            cut(other.y, x0 + m.x - 1, y0 + m.y - 1, b);
            for (int y = 0; y < th; y++) {
                const uint8_t *pa = a + y * SIDE, *pb = b + y * SIDE;
                for (int x = 0; x < tw + 2; x++)
                    columns[x] = static_cast<int16_t>(pa[x] + pa[x + SIDE] + pa[x + 2 * SIDE] - pb[x] - pb[x + SIDE] - pb[x + 2 * SIDE]);
                const int oy = y0 + y + m.y;
                const bool inside = oy >= 0 && oy < h;
                uint8_t* weight = weights + y * TILE;
                for (int x = 0; x < tw; x++) {
                    const int d = std::abs(columns[x] + columns[x + 1] + columns[x + 2]);
                    weight[x] = static_cast<uint8_t>(std::clamp((far - d) * slope >> 12, 0, inside ? FULL : 0));
                }
                // Nothing is known outside the other picture.
                for (int x = 0; x < std::min(tw, -(x0 + m.x)); x++) weight[x] = 0;
                for (int x = std::max(0, w - x0 - m.x); x < tw; x++) weight[x] = 0;
                const uint8_t* sample = pb + SIDE + 1;
                uint16_t* sum = &sumY[static_cast<size_t>(y0 + y) * w + x0];
                uint8_t* total = &weightY[static_cast<size_t>(y0 + y) * w + x0];
                for (int x = 0; x < tw; x++) {
                    sum[x] = static_cast<uint16_t>(sum[x] + weight[x] * sample[x]);
                    total[x] = static_cast<uint8_t>(total[x] + weight[x]);
                }
            }
            // Colour has half the size and takes the weight of its four samples of brightness.
            const int mx = m.x >= 0 ? (m.x + 1) / 2 : -((1 - m.x) / 2), my = m.y >= 0 ? (m.y + 1) / 2 : -((1 - m.y) / 2);
            for (int y = 0; y < th / 2; y++) {
                const int row = y0 / 2 + y, from = std::clamp(row + my, 0, h / 2 - 1);
                const uint8_t* mine = &first.vu[static_cast<size_t>(row) * w];
                const uint8_t* theirs = &other.vu[static_cast<size_t>(from) * w];
                const uint8_t* weight = weights + 2 * y * TILE;
                for (int x = 0; x < tw / 2; x++) {
                    const int at = x0 / 2 + x, there = std::clamp(at + mx, 0, w / 2 - 1);
                    int share = (weight[2 * x] + weight[2 * x + 1] + weight[2 * x + TILE] + weight[2 * x + 1 + TILE]) / 4;
                    const int v = theirs[2 * there], u = theirs[2 * there + 1];
                    if (std::abs(v - mine[2 * at]) > 40 || std::abs(u - mine[2 * at + 1]) > 40) share = 0;
                    const size_t i = static_cast<size_t>(row) * w + 2 * at;
                    sumVU[i] = static_cast<uint16_t>(sumVU[i] + share * v);
                    sumVU[i + 1] = static_cast<uint16_t>(sumVU[i + 1] + share * u);
                    uint8_t& total = weightVU[i / 2];
                    total = static_cast<uint8_t>(total + share);
                }
            }
        }
    });
}

void Stack::add(const Plane& y, const Plane& u, const Plane& v) {
    if (count == MOST) return;
    if (count > 0) {
        load(next, y, u, v);
        const auto moves = align(next);
        merge(next, moves, noise(next, moves));
        count++;
        return;
    }
    load(first, y, u, v);
    sumY.resize(first.y.size());
    sumVU.resize(first.vu.size());
    weightY.assign(first.y.size(), FULL);
    weightVU.assign(first.vu.size() / 2, FULL);
    parallel(h, [&](int begin, int end) {
        for (size_t i = static_cast<size_t>(begin) * w; i < static_cast<size_t>(end) * w; i++) sumY[i] = static_cast<uint16_t>(first.y[i] * FULL);
        for (size_t i = static_cast<size_t>(begin) * w / 2; i < static_cast<size_t>(end) * w / 2; i++) sumVU[i] = static_cast<uint16_t>(first.vu[i] * FULL);
    });
    count = 1;
}

void Stack::finish(const Look& look, uint8_t* out) const {
    if (count == 0) return;
    // A small copy shows how bright every region is.
    constexpr int SMALL = 8;
    const int lw = w / SMALL, lh = h / SMALL;
    std::vector<float> small(static_cast<size_t>(lw) * lh);
    parallel(lh, [&](int begin, int end) {
        for (int y = begin; y < end; y++) for (int x = 0; x < lw; x++) {
            float sum = 0;
            for (int i = 0; i < SMALL; i++) for (int j = 0; j < SMALL; j++) {
                const size_t at = static_cast<size_t>(y * SMALL + i) * w + x * SMALL + j;
                sum += static_cast<float>(sumY[at]) / static_cast<float>(weightY[at]);
            }
            small[static_cast<size_t>(y) * lw + x] = sum / (SMALL * SMALL);
        }
    });

    double light = 0;
    for (float value : small) light += std::pow(value / 255.0, 2.2);
    light /= static_cast<double>(small.size());
    const float gain = std::clamp(static_cast<float>(0.13 / std::max(light, 1e-5)), look.minGain, std::max(look.minGain, look.maxGain));
    // Dark parts get the whole gain, white stays white.
    float lift[257];
    for (int i = 0; i <= 256; i++) {
        const float value = std::max(static_cast<float>(i), 0.5f) / 255.0f, linear = std::pow(value, 2.2f);
        lift[i] = std::pow(linear * gain / (1 + linear * (gain - 1)), 1 / 2.2f) / value;
    }

    // A guided filter: the region around a sample, but not across edges, so that no halo appears.
    const int radius = std::max(2, lw / 40);
    const std::vector<float> mean = blur(small, lw, lh, radius);
    std::vector<float> square(small.size());
    for (size_t i = 0; i < small.size(); i++) square[i] = small[i] * small[i];
    square = blur(square, lw, lh, radius);
    std::vector<float> slope(small.size()), base(small.size());
    for (size_t i = 0; i < small.size(); i++) {
        const float variance = std::max(0.0f, square[i] - mean[i] * mean[i]);
        slope[i] = variance / (variance + 400);
        base[i] = mean[i] * (1 - slope[i]);
    }
    slope = blur(slope, lw, lh, radius);
    base = blur(base, lw, lh, radius);

    const bool plain = gain == 1 && look.detail == 1;
    uint8_t* outVU = out + static_cast<size_t>(w) * h;
    parallel(h / 2, [&](int begin, int end) {
        // Five rows of the clean picture at once.
        std::vector<float> above(static_cast<size_t>(w)), now(static_cast<size_t>(w)), below(static_cast<size_t>(w)), ratio(static_cast<size_t>(w));
        auto read = [&](int y, std::vector<float>& row) {
            const size_t at = static_cast<size_t>(std::clamp(y, 0, h - 1)) * w;
            for (int x = 0; x < w; x++) row[static_cast<size_t>(x)] = static_cast<float>(sumY[at + x]) / static_cast<float>(weightY[at + x]);
        };
        read(begin * 2 - 1, above);
        read(begin * 2, now);
        for (int y = begin * 2; y < end * 2; y++) {
            read(y + 1, below);
            const uint8_t* weight = &weightY[static_cast<size_t>(y) * w];
            uint8_t* row = out + static_cast<size_t>(y) * w;
            const float fy = std::clamp((static_cast<float>(y) + 0.5f) / SMALL - 0.5f, 0.0f, static_cast<float>(lh - 1));
            const int y1 = static_cast<int>(fy), y2 = std::min(lh - 1, y1 + 1);
            const float py = fy - static_cast<float>(y1);
            for (int x = 0; x < w; x++) {
                const int l = std::max(0, x - 1), r = std::min(w - 1, x + 1);
                const float here = now[static_cast<size_t>(x)];
                const float around = (above[l] + above[x] + above[r] + now[l] + here + now[r] + below[l] + below[x] + below[r]) / 9;
                // Where something moved, few pictures could help. A little blur hides the noise there.
                const float missing = 1 - static_cast<float>(weight[x]) / static_cast<float>(FULL * count);
                float value = here + (around - here) * 0.7f * missing * missing;
                float change = 1;
                if (!plain) {
                    const float fx = std::clamp((static_cast<float>(x) + 0.5f) / SMALL - 0.5f, 0.0f, static_cast<float>(lw - 1));
                    const int x1 = static_cast<int>(fx), x2 = std::min(lw - 1, x1 + 1);
                    const float px = fx - static_cast<float>(x1);
                    auto at = [&](const std::vector<float>& map) {
                        const float *t = &map[static_cast<size_t>(y1) * lw], *b = &map[static_cast<size_t>(y2) * lw];
                        return (t[x1] * (1 - px) + t[x2] * px) * (1 - py) + (b[x1] * (1 - px) + b[x2] * px) * py;
                    };
                    const float region = std::clamp(at(slope) * around + at(base), 0.0f, 255.0f);
                    const int step = static_cast<int>(region);
                    change = lift[step] + (lift[step + 1] - lift[step]) * (region - static_cast<float>(step));
                    value = change * (region + (value - region) * look.detail);
                }
                const float edge = here - around;
                value += look.sharpen * change * (1 - missing) * (edge > 1 ? edge - 1 : edge < -1 ? edge + 1 : 0);
                // The result has more steps than eight bits can hold. Dots in a fixed pattern keep smooth skies smooth.
                const float pattern = 0.06711056f * static_cast<float>(x) + 0.00583715f * static_cast<float>(y);
                const float dot = 52.9829189f * (pattern - std::floor(pattern));
                const float spread = plain && look.sharpen == 0 ? 0.5f : dot - std::floor(dot);
                row[x] = static_cast<uint8_t>(std::clamp(value + spread, 0.0f, 255.0f));
                ratio[static_cast<size_t>(x)] = change;
            }
            if (y % 2 == 0) {
                const size_t at = static_cast<size_t>(y / 2) * w;
                for (int x = 0; x < w / 2; x++) {
                    const float total = static_cast<float>(weightVU[at / 2 + x]);
                    // Colour follows the brightness, but a bit less, or the shadows look painted.
                    const float strength = 1 + (ratio[static_cast<size_t>(2 * x)] - 1) * 0.8f;
                    for (int i = 0; i < 2; i++) {
                        const float value = static_cast<float>(sumVU[at + 2 * x + i]) / total;
                        outVU[at + 2 * x + i] = static_cast<uint8_t>(std::clamp(128 + (value - 128) * strength + 0.5f, 0.0f, 255.0f));
                    }
                }
            }
            std::swap(above, now);
            std::swap(now, below);
        }
    });
}
