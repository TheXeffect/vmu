// XVMU: standalone VMU app — JNI bridge to the vendored libevmu core
// plus XD's vmu_link transport (vmu_link.cpp, verbatim).
//
// The session design is XD's Play VMU design (vmu_emu_jni.cpp in
// flycast-vmu3), minus the Flycast/Dreamcast coupling:
// - A dedicated native thread steps the emulator at a ~60 Hz cadence
//   (vc17's UI-thread polling ran slow and froze on autosave I/O;
//   Fix 3's thread is the fix, kept here).
// - The button mask is an atomic the UI writes lock-free; the thread
//   applies it right before each step slice.
// - The LCD is published into a snapshot under a tiny lock; the UI
//   copies it without ever blocking emulation.
// - Persistence is the raw 128 KB write-out through
//   EvmuIMemory_readBytes (EvmuFileManager_save is unimplemented in
//   libevmu), to a temp file renamed over the original, automatically
//   every 15 s and on demand — so an app kill loses at most seconds.
// - Every image is pre-validated (exact size + FAT/directory sanity)
//   before EvmuFileManager_load(): an unformatted (all-0xFF) image
//   segfaults the loader at this libevmu pin.
// - The VMU Mode button is never forwarded to the emulated gamepad:
//   EXIT_EX is unimplemented in the emulated BIOS and a Mode press
//   blanks the session (XD's finding). Leaving the app is the
//   Mode-equivalent. Sleep IS forwarded (mask bit 64).
// - The link attaches to the live session VMU, exactly like XD:
//   xdLinkEmuSlice runs on the session thread after each step, under
//   the same core mutex the link start/stop calls take (bounded).

#include <jni.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "vmu_link.h"

#include <gimbal/core/gimbal_result.h>
#include "evmu/hw/evmu_device.h"
#include "evmu/hw/evmu_lcd.h"
#include "evmu/hw/evmu_gamepad.h"
#include "evmu/types/evmu_ibehavior.h"
#include "evmu/types/evmu_imemory.h"
#include "evmu/fs/evmu_file_manager.h"

#include <android/log.h>
#define XVMU_LOG(...) __android_log_print(ANDROID_LOG_INFO, "XVMU", __VA_ARGS__)

namespace {

constexpr size_t kImageSize = 131072;	// 256 blocks x 512 bytes
constexpr uint64_t kSliceNs = 16666667;	// ~1/60 s
constexpr size_t kLcdPixels = 48 * 32;

std::mutex g_mutex;			// lifecycle + metadata
std::timed_mutex g_coreMutex;		// serialize stepping with link calls
EvmuDevice *g_device = nullptr;
std::string g_path;			// image file the session owns
std::string g_gameName;			// GAME file name ("" if none)
std::string g_error;			// last start failure, for the UI

std::thread g_emuThread;
std::atomic<bool> g_emuRun{false};
std::atomic<bool> g_threadDone{true};
std::mutex g_threadMutex;
std::condition_variable g_threadCv;
bool g_wedged = false;			// guarded by g_mutex
std::atomic<int> g_buttonMask{0};
std::mutex g_lcdMutex;
jint g_lcdFront[kLcdPixels];
bool g_lcdFrontValid = false;		// guarded by g_lcdMutex
std::atomic<uint64_t> g_frameSeq{0};

// ---------------------------------------------------------------------------
// Pre-validation: EvmuFileManager_load() segfaults on an unformatted
// (all-0xFF) image at the pinned libevmu, so never hand it an image
// that has not passed these checks. (XD's checks, verbatim logic.)
// Layout: block = 512 bytes, root block 255, directory blocks
// 241..253, entries 32 bytes, type byte 0x33 = data, 0xCC = game.
// ---------------------------------------------------------------------------
bool preValidateImage(const std::string& path, std::string& why)
{
	FILE *f = fopen(path.c_str(), "rb");
	if (f == nullptr) {
		why = "cannot open file";
		return false;
	}
	fseek(f, 0, SEEK_END);
	long size = ftell(f);
	if (size != (long)kImageSize) {
		why = "wrong size (not a 128 KB VMU image)";
		fclose(f);
		return false;
	}
	std::vector<uint8_t> img(kImageSize);
	fseek(f, 0, SEEK_SET);
	if (fread(img.data(), 1, kImageSize, f) != kImageSize) {
		why = "short read";
		fclose(f);
		return false;
	}
	fclose(f);

	const uint8_t *root = img.data() + 255 * 512;
	bool allFF = true, all00 = true;
	for (int i = 0; i < 512; i++) {
		if (root[i] != 0xFF) allFF = false;
		if (root[i] != 0x00) all00 = false;
	}
	if (allFF || all00) {
		why = "unformatted image (blank root block)";
		return false;
	}

	int files = 0;
	for (size_t off = 241 * 512; off + 32 <= 254 * 512; off += 32) {
		const uint8_t *e = img.data() + off;
		uint8_t type = e[0];
		if (type == 0x33 || type == 0xCC) {
			files++;
		} else if (type != 0x00) {
			bool padding = true;
			for (int i = 0; i < 32; i++)
				if (e[i] != 0xFF) { padding = false; break; }
			if (!padding) {
				why = "corrupt directory (bad file type)";
				return false;
			}
		}
	}
	if (files == 0) {
		why = "no files in image";
		return false;
	}
	return true;
}

bool snapshotFlash(std::vector<uint8_t>& img)
{
	EvmuIMemory *mem = EVMU_IMEMORY(g_device->pFileMgr);
	if (EvmuIMemory_capacity(mem) != kImageSize)
		return false;
	img.assign(kImageSize, 0);
	size_t off = 0;
	while (off < kImageSize) {
		size_t want = std::min<size_t>(4096, kImageSize - off);
		size_t got = want;
		EVMU_RESULT r = EvmuIMemory_readBytes(mem, (EvmuAddress)off, img.data() + off, &got);
		if (!GBL_RESULT_SUCCESS(r) || got != want)
			return false;
		off += got;
	}
	return true;
}

// Temp file + rename, so a kill mid-write never truncates the image.
bool writeImageFile(const std::string& path, const std::vector<uint8_t>& img)
{
	std::string tmp = path + ".xvmutmp";
	FILE *f = fopen(tmp.c_str(), "wb");
	if (f == nullptr)
		return false;
	bool ok = fwrite(img.data(), 1, img.size(), f) == img.size();
	if (fclose(f) != 0)
		ok = false;
	if (!ok) {
		remove(tmp.c_str());
		return false;
	}
	if (rename(tmp.c_str(), path.c_str()) != 0) {
		remove(tmp.c_str());
		return false;
	}
	return true;
}

// Caller holds g_mutex and g_device != nullptr.
bool saveLocked()
{
	std::vector<uint8_t> img;
	if (!snapshotFlash(img))
		return false;
	return writeImageFile(g_path, img);
}

// Worker holds g_coreMutex. Button mask bits: 1=Up 2=Down 4=Left
// 8=Right 16=A 32=B 64=Sleep. Mode deliberately absent — see header.
void applyButtonsLocked()
{
	int mask = g_buttonMask.load();
	EvmuGamepad *gp = g_device->pGamepad;
	gp->slowMotion = gp->fastForward = 0;
	gp->up    = (mask & 1) != 0;
	gp->down  = (mask & 2) != 0;
	gp->left  = (mask & 4) != 0;
	gp->right = (mask & 8) != 0;
	gp->a     = (mask & 16) != 0;
	gp->b     = (mask & 32) != 0;
	gp->sleep = (mask & 64) != 0;
}

// Worker holds g_coreMutex. NOTE: EvmuLcd_pixel() is implemented as
// (x, y) even though its header declares (row, col) — XD's finding.
// White = on, black = off; the Java side maps to LCD colors.
void publishLcdLocked()
{
	jint buf[kLcdPixels];
	for (int y = 0; y < 32; y++)
		for (int x = 0; x < 48; x++)
			buf[y * 48 + x] = EvmuLcd_pixel(g_device->pLcd, x, y)
					? (jint)0xFFFFFFFF : (jint)0xFF000000;
	{
		std::lock_guard<std::mutex> lcdLock(g_lcdMutex);
		memcpy(g_lcdFront, buf, sizeof(buf));
		g_lcdFrontValid = true;
	}
	g_frameSeq.fetch_add(1);
}

// The session thread: steps libevmu at real-time speed on a ~60 Hz
// cadence, advances the link shadow/protocol once per frame, and
// autosaves every 15 s (snapshot under a brief lock, file write
// holding no lock).
void emuThreadMain()
{
	auto last = std::chrono::steady_clock::now();
	auto lastSave = last;
	while (g_emuRun.load()) {
		auto frameStart = std::chrono::steady_clock::now();
		uint64_t elapsed = (uint64_t)std::chrono::duration_cast<std::chrono::nanoseconds>(frameStart - last).count();
		last = frameStart;
		if (elapsed > 250000000ull)
			elapsed = 250000000ull;	// cap catch-up after a suspend
		bool alive = false;
		{
			std::lock_guard<std::timed_mutex> lock(g_coreMutex);
			if (g_device != nullptr) {
				alive = true;
				applyButtonsLocked();
				uint64_t frameElapsed = elapsed;
				while (elapsed > 0 && g_emuRun.load()) {
					uint64_t step = std::min<uint64_t>(elapsed, kSliceNs);
					EvmuIBehavior_update(EVMU_IBEHAVIOR(g_device), step);
					elapsed -= step;
				}
				if (g_emuRun.load()) {
					xdLinkEmuSlice((unsigned)(frameElapsed * 6 / 1000));	// ns -> 6 MHz cycles
					publishLcdLocked();
				}
			}
		}
		if (!alive)
			break;
		if (frameStart - lastSave >= std::chrono::seconds(15)) {
			lastSave = frameStart;
			std::vector<uint8_t> img;
			std::string path;
			{
				std::lock_guard<std::timed_mutex> lock(g_coreMutex);
				if (g_device != nullptr && snapshotFlash(img))
					path = g_path;
			}
			if (!path.empty() && g_emuRun.load()) {
				bool ok = writeImageFile(path, img);
				XVMU_LOG("autosave: ok=%d path=%s", (int)ok, path.c_str());
			}
		}
		auto next = frameStart + std::chrono::nanoseconds(kSliceNs);
		auto now = std::chrono::steady_clock::now();
		if (next > now)
			std::this_thread::sleep_for(next - now);
	}
	{
		std::lock_guard<std::mutex> lock(g_threadMutex);
		g_threadDone = true;
	}
	g_threadCv.notify_all();
}

void startEmuThread()
{
	{
		std::lock_guard<std::mutex> lock(g_threadMutex);
		g_threadDone = false;
	}
	g_emuRun = true;
	g_emuThread = std::thread(emuThreadMain);
}

// Returns false when the thread wedged (detached; device leaked and
// the session is dead rather than hanging the caller — XD's rule).
bool stopEmuThread()
{
	g_emuRun = false;
	if (!g_emuThread.joinable())
		return true;
	bool done;
	{
		std::unique_lock<std::mutex> lock(g_threadMutex);
		done = g_threadCv.wait_for(lock, std::chrono::seconds(1),
				[] { return g_threadDone.load(); });
	}
	if (done) {
		g_emuThread.join();
		return true;
	}
	g_emuThread.detach();
	XVMU_LOG("stop: emu thread wedged, detached; session is dead");
	return false;
}

void stopSession()
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (g_wedged || g_device == nullptr)
		return;
	if (!stopEmuThread()) {
		xdLinkAbortSocket();	// socket thread never touches devices
		g_wedged = true;
		g_error = "The VMU stopped responding. Restart XVMU before playing again.";
		return;
	}
	// Session thread stopped: tear the link down (its detach never
	// writes an image), then final save of the session VMU.
	if (xdLinkIsActive())
		xdLinkStop();
	bool saved = saveLocked();
	XVMU_LOG("stop: saved=%d path=%s", (int)saved, g_path.c_str());
	EvmuDevice_unref(g_device);
	g_device = nullptr;
	g_path.clear();
	g_gameName.clear();
}

std::string fromJString(JNIEnv *env, jstring s)
{
	if (s == nullptr)
		return std::string();
	const char *chars = env->GetStringUTFChars(s, nullptr);
	std::string out = chars != nullptr ? chars : "";
	if (chars != nullptr)
		env->ReleaseStringUTFChars(s, chars);
	return out;
}

// Validate an image and read its GAME file name on a throwaway
// device; never starts a session and never writes.
bool inspectImage(const std::string& path, std::string& why, std::string& gameName)
{
	if (!preValidateImage(path, why))
		return false;
	EvmuDevice *dev = EvmuDevice_create();
	if (dev == nullptr) {
		why = "out of memory";
		return false;
	}
	EVMU_RESULT r = EvmuFileManager_load(dev->pFileMgr, path.c_str());
	if (!GBL_RESULT_SUCCESS(r)) {
		why = "VMU image failed to load";
		EvmuDevice_unref(dev);
		return false;
	}
	EvmuDirEntry *game = EvmuFileManager_game(dev->pFileMgr);
	if (game != nullptr) {
		char name[13];
		memcpy(name, game->fileName, 12);
		name[12] = '\0';
		gameName = name;
	}
	EvmuDevice_unref(dev);
	return true;
}

bool linkReadyLocked()
{
	return g_device != nullptr && g_emuRun.load() && !g_wedged;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL Java_com_xue_xvmu_NativeVmu_start(JNIEnv *env, jclass clazz, jstring path)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (g_wedged) {
		g_error = "The VMU stopped responding last time. Restart XVMU to play again.";
		return env->NewStringUTF(g_error.c_str());
	}
	if (g_device != nullptr)
		return env->NewStringUTF("");	// already running
	std::string p = fromJString(env, path);
	std::string why;
	if (!preValidateImage(p, why)) {
		g_error = "Unusable VMU image: " + why;
		XVMU_LOG("start refused: %s (%s)", p.c_str(), why.c_str());
		return env->NewStringUTF(g_error.c_str());
	}
	EvmuDevice *dev = EvmuDevice_create();
	if (dev == nullptr) {
		g_error = "Out of memory";
		return env->NewStringUTF(g_error.c_str());
	}
	EVMU_RESULT r = EvmuFileManager_load(dev->pFileMgr, p.c_str());
	if (!GBL_RESULT_SUCCESS(r)) {
		g_error = "VMU image failed to load";
		EvmuDevice_unref(dev);
		return env->NewStringUTF(g_error.c_str());
	}
	EvmuDirEntry *game = EvmuFileManager_game(dev->pFileMgr);
	g_gameName.clear();
	if (game != nullptr) {
		char name[13];
		memcpy(name, game->fileName, 12);
		name[12] = '\0';
		g_gameName = name;
	}
	g_device = dev;
	g_path = p;
	EvmuIBehavior_reset(EVMU_IBEHAVIOR(g_device));
	g_buttonMask = 0;
	{
		std::lock_guard<std::mutex> lcdLock(g_lcdMutex);
		g_lcdFrontValid = false;
	}
	g_frameSeq = 0;
	g_error.clear();
	XVMU_LOG("start: path=%s game=%s", g_path.c_str(), g_gameName.c_str());
	startEmuThread();
	return env->NewStringUTF("");
}

extern "C" JNIEXPORT void JNICALL Java_com_xue_xvmu_NativeVmu_stop(JNIEnv *env, jclass clazz)
{
	stopSession();
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_xue_xvmu_NativeVmu_isActive(JNIEnv *env, jclass clazz)
{
	return g_emuRun.load() ? JNI_TRUE : JNI_FALSE;
}

// Manual save: snapshot under a brief core lock, write holding none.
extern "C" JNIEXPORT jboolean JNICALL Java_com_xue_xvmu_NativeVmu_saveNow(JNIEnv *env, jclass clazz)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (g_device == nullptr || g_wedged)
		return JNI_FALSE;
	std::vector<uint8_t> img;
	{
		std::unique_lock<std::timed_mutex> core(g_coreMutex, std::chrono::milliseconds(500));
		if (!core.owns_lock() || !snapshotFlash(img))
			return JNI_FALSE;
	}
	return writeImageFile(g_path, img) ? JNI_TRUE : JNI_FALSE;
}

// Button mask bits: 1=Up 2=Down 4=Left 8=Right 16=A 32=B 64=Sleep.
extern "C" JNIEXPORT void JNICALL Java_com_xue_xvmu_NativeVmu_setButtons(JNIEnv *env, jclass clazz, jint mask)
{
	g_buttonMask.store(mask);
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_xue_xvmu_NativeVmu_copyPixels(JNIEnv *env, jclass clazz, jintArray pixels)
{
	if (pixels == nullptr)
		return JNI_FALSE;
	if (env->GetArrayLength(pixels) < (jsize)kLcdPixels)
		return JNI_FALSE;
	std::lock_guard<std::mutex> lcdLock(g_lcdMutex);
	if (!g_lcdFrontValid)
		return JNI_FALSE;
	env->SetIntArrayRegion(pixels, 0, (jsize)kLcdPixels, g_lcdFront);
	return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL Java_com_xue_xvmu_NativeVmu_frameSeq(JNIEnv *env, jclass clazz)
{
	return (jlong)g_frameSeq.load();
}

extern "C" JNIEXPORT jstring JNICALL Java_com_xue_xvmu_NativeVmu_inspectImage(JNIEnv *env, jclass clazz, jstring path)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	std::unique_lock<std::timed_mutex> core(g_coreMutex, std::chrono::milliseconds(75));
	if (g_wedged || !core.owns_lock())
		return nullptr;
	std::string why, gameName;
	if (!inspectImage(fromJString(env, path), why, gameName))
		return nullptr;
	return env->NewStringUTF(gameName.c_str());
}

extern "C" JNIEXPORT jstring JNICALL Java_com_xue_xvmu_NativeVmu_gameName(JNIEnv *env, jclass clazz)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	return env->NewStringUTF(g_gameName.c_str());
}

// ---- VMU link (Wi-Fi only; the same-device local mode is XD-internal) --
// Every start requires a running session. Device-touching calls take
// g_mutex plus a bounded g_coreMutex so they can never hang the UI.

extern "C" JNIEXPORT jstring JNICALL Java_com_xue_xvmu_NativeVmu_linkHostWifi(JNIEnv *env, jclass clazz)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (!linkReadyLocked())
		return env->NewStringUTF("Load a VMU first, then link");
	std::unique_lock<std::timed_mutex> core(g_coreMutex, std::chrono::milliseconds(500));
	if (!core.owns_lock())
		return env->NewStringUTF("VMU busy — try again in a second");
	std::string err;
	if (!xdLinkWifiStart(g_device, g_path, true, "", err))
		return env->NewStringUTF(err.c_str());
	XVMU_LOG("link: hosting on port %d", XD_LINK_PORT);
	return env->NewStringUTF("");
}

extern "C" JNIEXPORT jstring JNICALL Java_com_xue_xvmu_NativeVmu_linkJoinWifi(JNIEnv *env, jclass clazz, jstring ip)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (!linkReadyLocked())
		return env->NewStringUTF("Load a VMU first, then link");
	std::string ipStr = fromJString(env, ip);
	if (ipStr.empty())
		return env->NewStringUTF("No host address given");
	std::unique_lock<std::timed_mutex> core(g_coreMutex, std::chrono::milliseconds(500));
	if (!core.owns_lock())
		return env->NewStringUTF("VMU busy — try again in a second");
	std::string err;
	if (!xdLinkWifiStart(g_device, g_path, false, ipStr, err))
		return env->NewStringUTF(err.c_str());
	XVMU_LOG("link: joining %s", ipStr.c_str());
	return env->NewStringUTF("");
}

extern "C" JNIEXPORT void JNICALL Java_com_xue_xvmu_NativeVmu_linkStop(JNIEnv *env, jclass clazz)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (g_wedged)
		return;	// devices quarantined; socket already aborted
	std::unique_lock<std::timed_mutex> core(g_coreMutex, std::chrono::milliseconds(500));
	if (!core.owns_lock()) {
		XVMU_LOG("link stop: core busy, skipped");
		return;
	}
	if (xdLinkIsActive())
		xdLinkStop();
}

extern "C" JNIEXPORT jint JNICALL Java_com_xue_xvmu_NativeVmu_linkState(JNIEnv *env, jclass clazz)
{
	return (jint)xdLinkState();
}

extern "C" JNIEXPORT jstring JNICALL Java_com_xue_xvmu_NativeVmu_linkStatus(JNIEnv *env, jclass clazz)
{
	return env->NewStringUTF(xdLinkStatusText().c_str());
}

// The stuck-link escape hatch: resets the VMU program without
// unplugging the cable — for a game left polling a dead link,
// exactly like yanking and re-seating a real VMU.
extern "C" JNIEXPORT void JNICALL Java_com_xue_xvmu_NativeVmu_linkReset(JNIEnv *env, jclass clazz)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (!linkReadyLocked())
		return;
	std::unique_lock<std::timed_mutex> core(g_coreMutex, std::chrono::milliseconds(500));
	if (!core.owns_lock())
		return;
	xdLinkResetDevices(g_device);
	g_buttonMask = 0;
	XVMU_LOG("link: VMU reset from UI");
}
