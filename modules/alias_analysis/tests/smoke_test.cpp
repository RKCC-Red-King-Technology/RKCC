#include <cassert>
#include <iostream>
#include <string>

int main() {
    static_assert(__cplusplus >= 201703L, "C++17 or newer is required.");

    const std::string status = "Phase 0 toolchain smoke test passed";
    assert(!status.empty());
    std::cout << status << '\n';
    return 0;
}
