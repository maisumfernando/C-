// Proposes the next tokens by copying them from the text being rewritten.
#pragma once

#include <algorithm>
#include <cstdint>
#include <functional>
#include <string>
#include <vector>

namespace teclado {

/**
 * Revising a dictation keeps most of its words. This follows where the answer is in the source and
 * offers the words that come next there. When the model changes something (drops a "né", swaps a
 * word), it finds the way back to the source as soon as one or two words match again.
 */
class CopyDrafter {
public:
    void set_source(std::vector<int32_t> tokens, const std::function<std::string(int32_t)> & piece) {
        src_ = std::move(tokens);
        key_.clear();
        for (auto t : src_) key_.push_back(fold(piece(t)));
        pos_    = 0;
        prev_.clear();
        synced_ = !src_.empty(); // most answers start like the source
        size_   = 3;
    }

    std::vector<int32_t> propose(int limit) const {
        if (src_.empty() || !synced_ || pos_ >= src_.size()) return {};
        const size_t n = std::min<size_t>({(size_t) std::max(limit, 0), (size_t) size_, src_.size() - pos_});
        return {src_.begin() + (long) pos_, src_.begin() + (long) (pos_ + n)};
    }

    /** Tells the drafter what the model really wrote. */
    void accept(int32_t token, const std::string & piece) {
        if (src_.empty()) return;
        const std::string k = fold(piece);
        if (synced_ && pos_ < src_.size() && (src_[pos_] == token || (!k.empty() && key_[pos_] == k))) {
            pos_++;
            prev_ = k;
            return;
        }
        if (k.empty()) return; // punctuation or a line break added by the model: stay where we are
        // Look for this token a little ahead (words were dropped) or behind (a sentence was reordered).
        const size_t from = pos_ > kBehind ? pos_ - kBehind : 0;
        const size_t to   = std::min(src_.size(), pos_ + kAhead);
        size_t best = SIZE_MAX, best_cost = SIZE_MAX;
        for (size_t i = from; i < to; ++i) {
            if (key_[i] != k) continue;
            const bool pair = i > 0 && !prev_.empty() && key_[i - 1] == prev_;
            if (!pair && k.size() < 3) continue; // "a", "de", "o" alone prove nothing
            size_t cost = i >= pos_ ? i - pos_ : (pos_ - i) * 2;
            if (!pair) cost += 6;
            if (cost < best_cost) { best_cost = cost; best = i; }
        }
        prev_   = k;
        synced_ = best != SIZE_MAX;
        if (synced_) pos_ = best + 1;
    }

    /** Longer proposals while they are accepted, shorter when they miss. 3, 7 and 11 fill whole rows. */
    void feedback(int drafted, int accepted) {
        if (accepted >= drafted) size_ = std::min(size_ + 4, 11);
        else if (accepted * 2 < drafted) size_ = 3;
    }

private:
    static constexpr size_t kAhead  = 40;
    static constexpr size_t kBehind = 6;

    static std::string fold(const std::string & s) {
        std::string out;
        for (unsigned char c : s) {
            if (c == ' ' || c == '\n' || c == '\t' || c == ',' || c == '.' || c == '?' || c == '!' || c == ';' || c == ':') continue;
            out.push_back((char) (c >= 'A' && c <= 'Z' ? c + 32 : c));
        }
        return out;
    }

    std::vector<int32_t>     src_;
    std::vector<std::string> key_;
    std::string prev_;
    size_t pos_    = 0;
    bool   synced_ = false;
    int    size_   = 3;
};

} // namespace teclado
