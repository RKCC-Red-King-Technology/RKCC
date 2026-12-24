#pragma once

#include "source/source_location.h"

#include <memory>
#include <string>
#include <string_view>
#include <vector>

namespace rkcc::alias {

class DiagnosticEngine;

/**
 * @brief Owns an immutable loaded source text buffer and its source identity.
 */
struct SourceBuffer {
    std::string name;
    std::string content;
};

/**
 * @brief Owns loaded source buffers and computes byte-accurate source locations.
 *
 * SourceManager preserves raw line endings (LF, CRLF, standalone CR) so that
 * 0-based byte offsets always match positions in SourceBuffer::content.
 */
class SourceManager {
public:
    /**
     * @brief Loads an in-memory source string and returns a pointer-stable buffer reference.
     */
    const SourceBuffer& loadFromString(std::string_view source,
                                       std::string_view virtualName = "<string>");

    /**
     * @brief Reads a source file in binary mode to preserve exact byte offsets.
     *
     * Returns nullptr and reports an SRC-001 diagnostic if the file cannot be opened or read.
     */
    const SourceBuffer* loadFromFile(const std::string& filePath,
                                     DiagnosticEngine& diagnostics);

    /**
     * @brief Computes SourceLocation for a 0-based byte offset within buffer.
     *        Offsets past content.size() are clamped to content.size().
     */
    static SourceLocation locationAtOffset(const SourceBuffer& buffer, std::size_t targetOffset);

    std::size_t bufferCount() const noexcept { return buffers_.size(); }

private:
    std::vector<std::unique_ptr<SourceBuffer>> buffers_;
};

} // namespace rkcc::alias
