#include "source/source_manager.h"

#include "diagnostics/diagnostic_engine.h"

#include <algorithm>
#include <filesystem>
#include <fstream>
#include <system_error>

namespace rkcc::alias {

const SourceBuffer& SourceManager::loadFromString(std::string_view source,
                                                  std::string_view virtualName) {
    auto buffer = std::make_unique<SourceBuffer>();
    buffer->name = virtualName.empty() ? std::string("<string>") : std::string(virtualName);
    buffer->content.assign(source);
    const SourceBuffer& ref = *buffer;
    buffers_.push_back(std::move(buffer));
    return ref;
}

const SourceBuffer* SourceManager::loadFromFile(const std::string& filePath,
                                                DiagnosticEngine& diagnostics) {
    if (filePath.empty()) {
        const SourceLocation loc{"<none>", 0, 1, 1};
        diagnostics.reportError("SRC-001", CompilerPhase::Source,
                                "source file path is empty", SourceRange{loc, loc});
        return nullptr;
    }

    const SourceLocation loc{filePath, 0, 1, 1};
    std::error_code ec;
    const std::filesystem::path fsPath(filePath);
    if (std::filesystem::is_directory(fsPath, ec)) {
        diagnostics.reportError("SRC-001", CompilerPhase::Source,
                                "source path refers to a directory: '" + filePath + "'",
                                SourceRange{loc, loc});
        return nullptr;
    }

    // Open in binary mode so CRLF sequences are preserved verbatim and byte offsets stay exact.
    std::ifstream stream(fsPath, std::ios::in | std::ios::binary);
    if (!stream.is_open()) {
        diagnostics.reportError("SRC-001", CompilerPhase::Source,
                                "unable to open source file: '" + filePath + "'",
                                SourceRange{loc, loc});
        return nullptr;
    }

    std::string data;
    stream.seekg(0, std::ios::end);
    if (stream.good()) {
        const std::streamoff size = stream.tellg();
        if (size > 0) {
            data.reserve(static_cast<std::size_t>(size));
        }
        stream.seekg(0, std::ios::beg);
    } else {
        stream.clear();
    }

    char chunk[4096];
    while (stream.read(chunk, sizeof(chunk))) {
        data.append(chunk, static_cast<std::size_t>(stream.gcount()));
    }
    if (stream.gcount() > 0) {
        data.append(chunk, static_cast<std::size_t>(stream.gcount()));
    }
    if (stream.bad()) {
        diagnostics.reportError("SRC-001", CompilerPhase::Source,
                                "failed while reading source file: '" + filePath + "'",
                                SourceRange{loc, loc});
        return nullptr;
    }

    auto buffer = std::make_unique<SourceBuffer>();
    buffer->name = filePath;
    buffer->content = std::move(data);
    const SourceBuffer* ptr = buffer.get();
    buffers_.push_back(std::move(buffer));
    return ptr;
}

SourceLocation SourceManager::locationAtOffset(const SourceBuffer& buffer,
                                               std::size_t targetOffset) {
    const std::size_t clamped = std::min(targetOffset, buffer.content.size());
    std::size_t line = 1;
    std::size_t column = 1;

    for (std::size_t i = 0; i < clamped; ++i) {
        const char ch = buffer.content[i];
        if (ch == '\r') {
            // Treat CRLF as one logical newline so LF and CRLF report identical line numbers.
            if (i + 1 < clamped && buffer.content[i + 1] == '\n') {
                ++i;
            }
            ++line;
            column = 1;
        } else if (ch == '\n') {
            ++line;
            column = 1;
        } else {
            ++column;
        }
    }

    return SourceLocation{buffer.name, clamped, line, column};
}

} // namespace rkcc::alias
