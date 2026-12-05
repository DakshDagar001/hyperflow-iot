# G++ on Windows

HyperFlow's Windows compiler uses MSYS2 UCRT64. Install MSYS2 from [msys2.org](https://www.msys2.org/), update the base packages with `pacman -Suy` (restart the terminal if prompted and run it again), then install GCC from the UCRT64 environment:

```bash
pacman -S --needed mingw-w64-ucrt-x86_64-gcc
```

Add `C:\msys64\ucrt64\bin` to the Windows user `Path`, preserving existing entries. Verify with `g++ --version` and `where.exe g++`.

This project verified the compiler by compiling and running a temporary hello-world program in the MSYS2 UCRT64 environment. The temporary source and executable are removed after verification. This check does not run the PlatformIO native test suite.
