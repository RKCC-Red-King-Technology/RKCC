#include "diagnostics/diagnostic_engine.h"
#include "source/source_manager.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

struct TempDirGuard {
    std::filesystem::path dir;
    explicit TempDirGuard(std::filesystem::path p) : dir(std::move(p)) {
        std::error_code ec;
        std::filesystem::create_directories(dir, ec);
    }
    ~TempDirGuard() {
        std::error_code ec;
        std::filesystem::remove_all(dir, ec);
    }
};

void writeRawFile(const std::filesystem::path& path, const std::string& bytes) {
    std::ofstream out(path, std::ios::out | std::ios::binary | std::ios::trunc);
    out.write(bytes.data(), static_cast<std::streamsize>(bytes.size()));
}

} // namespace

int main() {
    using namespace rkcc::alias;

    // SM-001, SM-003, SM-010: String loading, empty source, ownership stability
    {
        SourceManager sm;
        const SourceBuffer& b1 = sm.loadFromString("int a = 10;\nint *p = &a;", "inline.cpp");
        const SourceBuffer& b2 = sm.loadFromString("", "");
        CHECK(sm.bufferCount() == 2);
        CHECK(b1.name == "inline.cpp");
        CHECK(b1.content == "int a = 10;\nint *p = &a;");
        CHECK(b2.name == "<string>");
        CHECK(b2.content.empty());
    }

    // SM-002, SM-005, SM-006, SM-007, SM-008, SM-009, SM-011: File loading with LF, CRLF, spaces, no trailing newline
    const TempDirGuard tmp(std::filesystem::temp_directory_path() / "rkcc_aa_sm_test dir");
    {
        const auto lfFile = tmp.dir / "lf sample.cpp";
        writeRawFile(lfFile, "int a = 1;\nint b = 2;"); // no trailing newline

        const auto crlfFile = tmp.dir / "crlf sample.cpp";
        writeRawFile(crlfFile, "int a = 1;\r\nint b = 2;\r\n");

        SourceManager sm;
        DiagnosticEngine diag;

        const SourceBuffer* lfBuf = sm.loadFromFile(lfFile.string(), diag);
        CHECK(lfBuf != nullptr);
        CHECK(!diag.hasErrors());
        CHECK(lfBuf->content == "int a = 1;\nint b = 2;");

        const SourceLocation locLine2Start = SourceManager::locationAtOffset(*lfBuf, 11);
        CHECK(locLine2Start.line == 2);
        CHECK(locLine2Start.column == 1);
        CHECK(locLine2Start.offset == 11);

        const SourceLocation clamped = SourceManager::locationAtOffset(*lfBuf, 9999);
        CHECK(clamped.offset == lfBuf->content.size());
        CHECK(clamped.line == 2);
        CHECK(clamped.column == 11);

        const SourceBuffer* crlfBuf = sm.loadFromFile(crlfFile.string(), diag);
        CHECK(crlfBuf != nullptr);
        CHECK(!diag.hasErrors());
        // Preserve raw CRLF bytes rather than stripping '\r'
        CHECK(crlfBuf->content == "int a = 1;\r\nint b = 2;\r\n");
        const SourceLocation crlfLine2 = SourceManager::locationAtOffset(*crlfBuf, 12);
        CHECK(crlfLine2.line == 2);
        CHECK(crlfLine2.column == 1);
    }

    // SM-004, SM-012: Missing file, empty path, directory path
    {
        SourceManager sm;
        DiagnosticEngine diag;

        CHECK(sm.loadFromFile((tmp.dir / "does_not_exist.cpp").string(), diag) == nullptr);
        CHECK(diag.errorCount() == 1);
        CHECK(diag.diagnostics()[0].code == "SRC-001");
        CHECK(diag.diagnostics()[0].phase == CompilerPhase::Source);

        CHECK(sm.loadFromFile("", diag) == nullptr);
        CHECK(diag.errorCount() == 2);

        CHECK(sm.loadFromFile(tmp.dir.string(), diag) == nullptr);
        CHECK(diag.errorCount() == 3);
    }

    if (gFailures != 0) {
        std::cerr << "source_manager_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "source_manager_test: all checks passed (12 cases)\n";
    return 0;
}
