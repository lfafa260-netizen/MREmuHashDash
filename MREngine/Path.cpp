#include "Path.h"
#include "MREApi/CharSet.h"
#include <regex>
#include <vmio.h>

#ifdef ANDROID
#include <android/native_activity.h>
#include <SFML/System/NativeActivity.hpp>
#endif

using namespace std::string_literals;

namespace Path {

namespace {

#ifdef ANDROID
	// The emulated filesystem lives in the app-specific external files
	// directory (Android/data/<package>/files/MREmu). Unlike the previous
	// shared "/sdcard/MREmu" location, it is always writable without any
	// storage permission. It is resolved lazily because the native activity
	// only exists once android_main is running.
	fs::path android_base_path() {
		if (ANativeActivity* activity = sf::getNativeActivity()) {
			if (activity->externalDataPath && activity->externalDataPath[0] != '\0')
				return fs::path(activity->externalDataPath) / "MREmu";
			if (activity->internalDataPath && activity->internalDataPath[0] != '\0')
				return fs::path(activity->internalDataPath) / "MREmu";
		}
		return fs::path("/sdcard/Android/data/com.ximikboda.mremu/files/MREmu");
	}
#endif

	const fs::path& base_path() {
#ifdef ANDROID
		static const fs::path path = android_base_path();
#else
		static const fs::path path = "./";
#endif
		return path;
	}

} // namespace

	void init_directories()
	{
		std::error_code ec;
#ifdef ANDROID
		fs::create_directories(base_path(), ec);
#endif
		fs::create_directories(base_path() / fs::path("fs").make_preferred(), ec);
		fs::create_directories(base_path() / fs::path("fs/e").make_preferred(), ec);
		fs::create_directories(base_path() / fs::path("fs/c").make_preferred(), ec);
		fs::create_directories(base_path() / fs::path("fs/d").make_preferred(), ec);

		fs::create_directories(get_screenshots_path(), ec);

		fs::create_directories(base_path() / fs::path("fs/e/mre").make_preferred(), ec);
	}

	fs::path get_screenshots_path() {
		return (base_path() / fs::path("screenshots")).make_preferred();
	}

	fs::path UCS2_to_path(const VMWSTR wstr) {
		auto u8str = ucs2_to_utf8(wstr);
#ifndef WIN32
		std::replace(u8str.begin(), u8str.end(), '\\', '/');
#endif
		return u8str;
	}

	fs::path path_from_emu(fs::path path) { // TODO rewrite this
		fs::path res = base_path() / "fs";

		std::string root_n;
		fs::path path_relative = "";
#ifdef WIN32
		root_n = path.root_name().string();
		path_relative = path.relative_path();
#else
		std::wstring str = path.wstring();
		std::replace(str.begin(), str.end(), L'\\', L'/');
		path = str;

		auto it = path.begin();
		if (it == path.end())
			return "";
		root_n = *it;
		it++;
		while (it != path.end()) {
			path_relative /= *it;
			it++;
		}
#endif

		if (root_n.size()) {
			root_n.resize(1);
			if (root_n[0] >= 'A' && root_n[0] <= 'Z')
				root_n[0] -= 'A' - 'a';
			res /= fs::path(root_n);
		}
		else
			res /= "e";

		res /= path_relative;
		res = res.make_preferred(); //works only on windows(
		//std::wcout << "path_from_emu: " << path << " to " << res << '\n';
		return res;
	}

	fs::path path_from_emu(const VMWSTR str) {
		return path_from_emu(UCS2_to_path(str));
	}
}