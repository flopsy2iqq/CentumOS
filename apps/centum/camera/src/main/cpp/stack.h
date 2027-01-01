// Puts several pictures of the same scene on top of each other. Noise differs from picture to picture, the scene does not,
// so the sum is cleaner than any of them. What moved is taken from the first picture only.
#pragma once

#include <cstdint>
#include <utility>
#include <vector>

struct Plane {
    const uint8_t* data;
    int stride; // bytes from row to row
    int step;   // bytes from sample to sample
};

struct Look {
    float minGain = 1;   // how much brighter the picture becomes, at least
    float maxGain = 1;   // and at most, when it is dark
    float detail = 1;    // contrast of small things, 1 leaves it
    float sharpen = 0;   // strength of edges
};

class Stack {
public:
    static constexpr int MOST = 15;

    // Both sizes are even.
    Stack(int width, int height);

    // The first picture sets the position of all others. Pictures after the fifteenth are ignored.
    void add(const Plane& y, const Plane& u, const Plane& v);

    // Writes the result as NV21: width * height bytes of brightness, then pairs of V and U.
    void finish(const Look& look, uint8_t* out) const;

    int frames() const { return count; }

    // Larger for a sharper picture. Compares pictures of one series.
    static double sharpness(const Plane& y, int width, int height);

private:
    struct Move { int x, y; };
    // How the hand moved between two pictures, in samples of the picture at 1/4.
    struct Hand {
        float x = 0, y = 0, zoom = 0, turn = 0, centreX = 0, centreY = 0;
        std::pair<float, float> at(float px, float py) const {
            px -= centreX;
            py -= centreY;
            return {x + zoom * px - turn * py, y + zoom * py + turn * px};
        }
    };
    struct Frame {
        std::vector<uint8_t> y, vu, quarter, sixteenth;
    };

    void load(Frame& frame, const Plane& y, const Plane& u, const Plane& v) const;
    std::vector<Move> align(const Frame& other) const;
    Hand follow(const std::vector<Move>& moves, const std::vector<uint8_t>& busy) const;
    bool sameColour(const Frame& other, int tx, int ty, Move quarter) const;
    int noise(const Frame& other, const std::vector<Move>& moves) const;
    void merge(const Frame& other, const std::vector<Move>& moves, int noise);

    const int w, h, qw, qh, sw, sh, gridW, gridH;
    int count = 0;
    Frame first, next;
    std::vector<uint16_t> sumY, sumVU;
    std::vector<uint8_t> weightY, weightVU;
};
