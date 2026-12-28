#include "App.h"
#include "Memory.h"
#include "Bridge.h"
#include "Path.h"
#include "miniz.h"
#include <fstream>
#include <sstream>
#include <vmsys.h>
#ifdef WIN32
#include <io.h>
#else
#include <unistd.h>
#include <cerrno>
#endif

bool App::load(std::ifstream &in) {
	if (!in.is_open())
		return false;
	in.seekg(0, std::ios::end);
	std::streampos end_pos = in.tellg();
	if (end_pos < 0)
		return false;
	size_t file_size = (size_t)end_pos;
	in.seekg(0, std::ios::beg);
	file_context.resize(file_size);
	in.read((char*)file_context.data(), file_size);
	in.close();
	return in.good() || in.eof();
}

bool App::load(fs::path path, bool local) {
	path_is_local = local;

	if (path_is_local) {
		real_path = Path::path_from_emu(path);
		this->path = path;
	}
	else
		real_path = path;

	std::ifstream in(real_path, std::ios::in | std::ios::binary | std::ios::ate);

	return load(in);
}

bool App::load(int fd, fs::path path) {
    this->path = path;
    real_path = path;

    // The fd is owned by this call from here on.
    struct FdGuard {
        int fd;
        ~FdGuard() { if (fd >= 0) close(fd); }
    } guard{fd};

    if (fd < 0)
        return false;

    off_t size = lseek(fd, 0, SEEK_END);
    if (size < 0 || lseek(fd, 0, SEEK_SET) < 0)
        return false;

    file_context.resize((size_t)size);

    // A single read() is not guaranteed to return the whole file (short
    // reads happen with SAF/MediaProvider-backed descriptors), so loop
    // until the buffer is full or EOF/error is reached.
    size_t offset = 0;
    while (offset < (size_t)size) {
        ssize_t n = read(fd, (char*)file_context.data() + offset, (size_t)size - offset);
        if (n < 0) {
            if (errno == EINTR)
                continue;
            return false;
        }
        if (n == 0)
            break; // EOF before the reported size
        offset += (size_t)n;
    }

    if (offset == 0)
        return false;
    file_context.resize(offset);
    return true;
}

#define APP_TO_THIS(x) this->x = app->x;

void App::init_from(App* app) {
	APP_TO_THIS(file_context);

	APP_TO_THIS(path);
	APP_TO_THIS(real_path);
	APP_TO_THIS(path_is_local);
}
