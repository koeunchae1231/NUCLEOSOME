#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#define _WIN32_WINNT 0x0A00
#include <windows.h>
#include <userenv.h>
#include <sddl.h>
#include <shlobj.h>
#include <bcrypt.h>
#include <aclapi.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iomanip>
#include <sstream>
#include <map>
#include <memory>
#include <stdexcept>
#include <algorithm>
#include <cwctype>
#include <vector>
#include <set>
#include <cstring>
#include <functional>

namespace fs = std::filesystem;
using std::wstring;
constexpr wchar_t entry[] = L"C:\\Program Files\\LibreOffice\\program\\soffice.exe";
constexpr wchar_t worker[] = L"C:\\Program Files\\LibreOffice\\program\\soffice.bin";
constexpr wchar_t entryHash[] = L"B5C4D2AE9FB6F83813D8BFFAF0256FF232313431194487D87BD0169D526DB91F";
constexpr char fixture[] = "NUCLEOSOME GATE02 SYNTHETIC PDF COMPATIBILITY\r\n";

struct Handle {
    HANDLE value = nullptr;
    explicit Handle(HANDLE h = nullptr) : value(h) {}
    Handle(const Handle&) = delete;
    ~Handle() { if (value && value != INVALID_HANDLE_VALUE) CloseHandle(value); }
};
struct LocalMemory { void operator()(void* p) const { if (p) LocalFree(p); } };
struct TaskMemory { void operator()(void* p) const { if (p) CoTaskMemFree(p); } };
struct SidMemory { void operator()(void* p) const { if (p) FreeSid(p); } };
using LocalPtr = std::unique_ptr<void, LocalMemory>;

void fail(const char* operation, DWORD code) {
    throw std::runtime_error(std::string(operation) + " code=" + std::to_string(code));
}
void check(BOOL ok, const char* operation) {
    if (!ok) fail(operation, GetLastError());
}
void log(const wstring& message) {
    SYSTEMTIME t{};
    GetSystemTime(&t);
    wchar_t utc[40];
    swprintf_s(utc, L"%04u-%02u-%02uT%02u:%02u:%02u.%03uZ", t.wYear, t.wMonth,
        t.wDay, t.wHour, t.wMinute, t.wSecond, t.wMilliseconds);
    std::wcout << utc << L" " << message << std::endl;
}
std::vector<BYTE> tokenData(HANDLE token, TOKEN_INFORMATION_CLASS type) {
    DWORD size = 0;
    if (GetTokenInformation(token, type, nullptr, 0, &size) ||
        GetLastError() != ERROR_INSUFFICIENT_BUFFER || !size || size > 65536)
        throw std::runtime_error("Invalid token query size");
    std::vector<BYTE> bytes(size);
    check(GetTokenInformation(token, type, bytes.data(), size, &size), "GetTokenInformation");
    return bytes;
}
wstring sidText(PSID sid) {
    LPWSTR text = nullptr;
    check(ConvertSidToStringSidW(sid, &text), "ConvertSidToStringSidW");
    LocalPtr storage(text);
    return text;
}
wstring standardUser() {
    Handle token;
    check(OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token.value), "Open caller token");
    auto identity = tokenData(token.value, TokenUser);
    auto groups = tokenData(token.value, TokenGroups);
    auto elevated = tokenData(token.value, TokenElevation);
    const auto list = reinterpret_cast<const TOKEN_GROUPS*>(groups.data());
    if (reinterpret_cast<const TOKEN_ELEVATION*>(elevated.data())->TokenIsElevated)
        throw std::runtime_error("Use an existing standard user");
    for (DWORD i = 0; i < list->GroupCount; ++i)
        if (IsWellKnownSid(list->Groups[i].Sid, WinBuiltinAdministratorsSid))
            throw std::runtime_error("Administrator group is present in caller token");
    const auto sid = reinterpret_cast<const TOKEN_USER*>(identity.data())->User.Sid;
    if (IsWellKnownSid(sid, WinLocalSystemSid) || IsWellKnownSid(sid, WinLocalServiceSid) ||
        IsWellKnownSid(sid, WinNetworkServiceSid)) throw std::runtime_error("Service identity rejected");
    return sidText(sid);
}
void plain(const fs::path& path, bool directory) {
    DWORD attrs = GetFileAttributesW(path.c_str());
    if (attrs == INVALID_FILE_ATTRIBUTES) fail("GetFileAttributesW", GetLastError());
    if ((attrs & FILE_ATTRIBUTE_REPARSE_POINT) || ((attrs & FILE_ATTRIBUTE_DIRECTORY) != 0) != directory)
        throw std::runtime_error("Unexpected file type or reparse point");
}
void parents(const fs::path& path) {
    if (!path.is_absolute() || GetDriveTypeW(path.root_path().c_str()) != DRIVE_FIXED)
        throw std::runtime_error("Expected absolute fixed-drive path");
    auto current = path.root_path();
    plain(current, true);
    for (auto& part : path.relative_path()) { current /= part; plain(current, true); }
}
wstring owner(const fs::path& path) {
    PSID sid = nullptr;
    PSECURITY_DESCRIPTOR descriptor = nullptr;
    DWORD result = GetNamedSecurityInfoW(const_cast<LPWSTR>(path.c_str()), SE_FILE_OBJECT,
        OWNER_SECURITY_INFORMATION, &sid, nullptr, nullptr, nullptr, &descriptor);
    LocalPtr storage(descriptor);
    if (result != ERROR_SUCCESS) fail("GetNamedSecurityInfoW owner", result);
    return sidText(sid);
}
void makeDir(const fs::path& path, const wstring& sddl) {
    PSECURITY_DESCRIPTOR descriptor = nullptr;
    check(ConvertStringSecurityDescriptorToSecurityDescriptorW(sddl.c_str(), SDDL_REVISION_1,
        &descriptor, nullptr), "parse directory SDDL");
    LocalPtr storage(descriptor);
    SECURITY_ATTRIBUTES attributes{sizeof(attributes), descriptor, FALSE};
    check(CreateDirectoryW(path.c_str(), &attributes), "exclusive directory creation");
}
void setProtectedDacl(const fs::path& path, const wstring& sddl) {
    PSECURITY_DESCRIPTOR descriptor = nullptr;
    check(ConvertStringSecurityDescriptorToSecurityDescriptorW(sddl.c_str(), SDDL_REVISION_1,
        &descriptor, nullptr), "parse root DACL");
    LocalPtr storage(descriptor);
    BOOL present, defaulted;
    PACL dacl = nullptr;
    check(GetSecurityDescriptorDacl(descriptor, &present, &dacl, &defaulted), "read root DACL");
    if (!present || !dacl) throw std::runtime_error("Root DACL missing");
    DWORD result = SetNamedSecurityInfoW(const_cast<LPWSTR>(path.c_str()), SE_FILE_OBJECT,
        DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION, nullptr, nullptr, dacl, nullptr);
    if (result != ERROR_SUCCESS) fail("set protected DACL", result);
}
bool sameAces(PACL expected, PACL actual) {
    if (!expected || !actual || !IsValidAcl(expected) || !IsValidAcl(actual) ||
        expected->AceCount != actual->AceCount) return false;
    for (DWORD i = 0; i < expected->AceCount; ++i) {
        void* left = nullptr;
        void* right = nullptr;
        check(GetAce(expected, i, &left) && GetAce(actual, i, &right), "read ACE");
        WORD length = static_cast<ACE_HEADER*>(left)->AceSize;
        if (length != static_cast<ACE_HEADER*>(right)->AceSize || std::memcmp(left, right, length) != 0)
            return false;
    }
    return true;
}
void verifySecurity(const fs::path& path, const wstring& sddl, const wstring& user,
    bool directory, bool lowLabel) {
    plain(path, directory);
    PSECURITY_DESCRIPTOR expected = nullptr, actual = nullptr;
    check(ConvertStringSecurityDescriptorToSecurityDescriptorW(sddl.c_str(), SDDL_REVISION_1,
        &expected, nullptr), "parse expected security descriptor");
    LocalPtr expectedStorage(expected);
    PACL expectedDacl = nullptr, expectedLabel = nullptr, actualDacl = nullptr, actualLabel = nullptr;
    BOOL present, defaulted;
    check(GetSecurityDescriptorDacl(expected, &present, &expectedDacl, &defaulted), "get expected DACL");
    if (!present || !expectedDacl) throw std::runtime_error("Missing expected DACL");
    if (lowLabel) {
        check(GetSecurityDescriptorSacl(expected, &present, &expectedLabel, &defaulted), "get expected label ACL");
        if (!present || !expectedLabel) throw std::runtime_error("Missing expected label");
    }
    PSID actualOwner = nullptr;
    SECURITY_INFORMATION fields = OWNER_SECURITY_INFORMATION | DACL_SECURITY_INFORMATION;
    if (lowLabel) fields |= LABEL_SECURITY_INFORMATION;
    DWORD result = GetNamedSecurityInfoW(const_cast<LPWSTR>(path.c_str()), SE_FILE_OBJECT, fields,
        &actualOwner, nullptr, &actualDacl, lowLabel ? &actualLabel : nullptr, &actual);
    LocalPtr actualStorage(actual);
    if (result != ERROR_SUCCESS) fail("query actual security descriptor", result);
    SECURITY_DESCRIPTOR_CONTROL control;
    DWORD revision;
    check(GetSecurityDescriptorControl(actual, &control, &revision), "query descriptor control");
    if (!actualOwner || sidText(actualOwner) != user || !(control & SE_DACL_PROTECTED) ||
        !sameAces(expectedDacl, actualDacl) || (lowLabel && !sameAces(expectedLabel, actualLabel)))
        throw std::runtime_error("Applied owner, DACL or mandatory label differs from policy");
    log(L"security_verified path=" + path.native() + (lowLabel ? L" label=low,no-write-up" : L" label=not-requested"));
}
void marker(const fs::path& path, const std::string& data) {
    Handle file(CreateFileW(path.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_NEW,
        FILE_ATTRIBUTE_NORMAL | FILE_FLAG_WRITE_THROUGH, nullptr));
    check(file.value != INVALID_HANDLE_VALUE, "create marker or fixture");
    DWORD count = 0;
    check(WriteFile(file.value, data.data(), static_cast<DWORD>(data.size()), &count, nullptr), "write fixture or marker");
    if (count != data.size()) throw std::runtime_error("Short write");
    check(FlushFileBuffers(file.value), "flush fixture or marker");
}
void publishState(const fs::path& path, const std::string& data) {
    auto next = path;
    next += L".new";
    marker(next, data);
    check(MoveFileExW(next.c_str(), path.c_str(), MOVEFILE_WRITE_THROUGH), "publish durable state");
}
bool hasFile(const fs::path& file) {
    DWORD attrs = GetFileAttributesW(file.c_str());
    if (attrs == INVALID_FILE_ATTRIBUTES && GetLastError() == ERROR_FILE_NOT_FOUND) return false;
    plain(file, false);
    return true;
}
bool proves(const fs::path& file, const std::string& expected) {
    if (!hasFile(file) || fs::file_size(file) != expected.size()) return false;
    std::ifstream stream(file, std::ios::binary);
    std::string actual(expected.size(), '\0');
    return static_cast<bool>(stream.read(actual.data(), static_cast<std::streamsize>(actual.size()))) && actual == expected;
}
void removeTree(const fs::path& root) {
    plain(root, true);
    for (const auto& item : fs::recursive_directory_iterator(root))
        plain(item.path(), item.is_directory());
    fs::remove_all(root);
    DWORD attrs = GetFileAttributesW(root.c_str());
    if (attrs != INVALID_FILE_ATTRIBUTES || GetLastError() != ERROR_FILE_NOT_FOUND)
        throw std::runtime_error("Trial tree absence not verified");
}
wstring hash(HANDLE file) {
    BCRYPT_ALG_HANDLE algorithm = nullptr;
    BCRYPT_HASH_HANDLE h = nullptr;
    auto disposeAlgorithm = [](void* value) { BCryptCloseAlgorithmProvider(value, 0); };
    auto disposeHash = [](void* value) { BCryptDestroyHash(value); };
    if (BCryptOpenAlgorithmProvider(&algorithm, BCRYPT_SHA256_ALGORITHM, nullptr, 0) < 0)
        throw std::runtime_error("BCryptOpenAlgorithmProvider failed");
    std::unique_ptr<void, decltype(disposeAlgorithm)> a(algorithm, disposeAlgorithm);
    if (BCryptCreateHash(algorithm, &h, nullptr, 0, nullptr, 0, 0) < 0)
        throw std::runtime_error("BCryptCreateHash failed");
    std::unique_ptr<void, decltype(disposeHash)> b(h, disposeHash);
    BYTE buffer[65536], digest[32];
    DWORD count;
    do {
        check(ReadFile(file, buffer, sizeof(buffer), &count, nullptr), "read hash input");
        if (count && BCryptHashData(h, buffer, count, 0) < 0) throw std::runtime_error("BCryptHashData failed");
    } while (count);
    if (BCryptFinishHash(h, digest, sizeof(digest), 0) < 0) throw std::runtime_error("BCryptFinishHash failed");
    std::wostringstream text;
    for (auto byte : digest) text << std::setw(2) << std::setfill(L'0') << std::uppercase << std::hex << unsigned(byte);
    return text.str();
}
wstring quoted(const wstring& value) {
    if (value.find(L'"') != wstring::npos || value.empty() || value.back() == L'\\')
        throw std::runtime_error("Unsupported path quoting");
    return L"\"" + value + L"\"";
}
wstring fileUri(const fs::path& path) {
    auto text = path.generic_wstring();
    int size = WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, text.c_str(), -1, nullptr, 0, nullptr, nullptr);
    check(size > 0, "size profile URI");
    std::string utf8(size, '\0');
    check(WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, text.c_str(), -1, utf8.data(), size,
        nullptr, nullptr) == size, "convert profile URI");
    std::wostringstream uri;
    uri << L"file:///";
    for (unsigned char c : utf8) {
        if (!c) break;
        if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') ||
            c == '-' || c == '_' || c == '.' || c == '~' || c == '/' || c == ':') uri << wchar_t(c);
        else uri << L'%' << std::setw(2) << std::setfill(L'0') << std::uppercase << std::hex << unsigned(c);
    }
    return uri.str();
}
struct Attributes {
    std::vector<BYTE> bytes;
    PPROC_THREAD_ATTRIBUTE_LIST list = nullptr;
    Attributes() {
        SIZE_T size = 0;
        if (InitializeProcThreadAttributeList(nullptr, 2, 0, &size) ||
            GetLastError() != ERROR_INSUFFICIENT_BUFFER || !size) throw std::runtime_error("Unexpected attribute list size");
        bytes.resize(size);
        auto pointer = reinterpret_cast<PPROC_THREAD_ATTRIBUTE_LIST>(bytes.data());
        check(InitializeProcThreadAttributeList(pointer, 2, 0, &size), "initialize attributes");
        list = pointer;
    }
    ~Attributes() { if (list) DeleteProcThreadAttributeList(list); }
};
DWORD active(HANDLE job, DWORD* total = nullptr) {
    JOBOBJECT_BASIC_ACCOUNTING_INFORMATION data{};
    check(QueryInformationJobObject(job, JobObjectBasicAccountingInformation, &data, sizeof(data), nullptr), "query Job");
    if (total) *total = data.TotalProcesses;
    return data.ActiveProcesses;
}
void drain(HANDLE job, ULONGLONG deadline, DWORD& count) {
    while (active(job, &count) != 0) {
        if (GetTickCount64() >= deadline) throw std::runtime_error("Job drain timed out");
        Sleep(50);
    }
}
using ProcessStamp = std::pair<DWORD, ULONGLONG>;
// Positive member samples, not a complete event trace. A short-lived writer may be missed.
void observeJob(HANDLE job, std::set<ProcessStamp>& observed) {
    constexpr DWORD capacity = 128;
    constexpr DWORD size = FIELD_OFFSET(JOBOBJECT_BASIC_PROCESS_ID_LIST, ProcessIdList) + capacity * sizeof(ULONG_PTR);
    struct List {
        DWORD assigned, count;
        ULONG_PTR ids[capacity];
    } list{};
    if (!QueryInformationJobObject(job, JobObjectBasicProcessIdList, &list, size, nullptr)) {
        if (GetLastError() == ERROR_MORE_DATA) throw std::runtime_error("Job PID sample exceeds capacity");
        check(FALSE, "query Job PID list");
    }
    if (list.count > capacity) throw std::runtime_error("Invalid Job PID sample");
    for (DWORD index = 0; index < list.count; ++index) {
        DWORD pid = static_cast<DWORD>(list.ids[index]);
        Handle member(OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, pid));
        BOOL belongs;
        FILETIME born, exit, kernel, user;
        if (!member.value || !IsProcessInJob(member.value, job, &belongs) || !belongs ||
            !GetProcessTimes(member.value, &born, &exit, &kernel, &user)) continue;
        ULARGE_INTEGER time;
        time.LowPart = born.dwLowDateTime; time.HighPart = born.dwHighDateTime;
        if (observed.emplace(pid, time.QuadPart).second)
            log(L"job_member pid=" + std::to_wstring(pid) + L" start_filetime=" + std::to_wstring(time.QuadPart));
    }
}
void convert(const fs::path& work, PSID sid, bool& childExitVerified,
    const std::function<void()>& verifyBeforeResume) {
    Handle job(CreateJobObjectW(nullptr, nullptr));
    check(job.value != nullptr, "create unnamed Job");
    JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits{};
    limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
    check(SetInformationJobObject(job.value, JobObjectExtendedLimitInformation, &limits, sizeof(limits)), "set Job limits");
    SECURITY_CAPABILITIES capabilities{sid, nullptr, 0, 0};
    Attributes attrs;
    check(UpdateProcThreadAttribute(attrs.list, 0, PROC_THREAD_ATTRIBUTE_SECURITY_CAPABILITIES,
        &capabilities, sizeof(capabilities), nullptr, nullptr), "set AppContainer");
    check(UpdateProcThreadAttribute(attrs.list, 0, PROC_THREAD_ATTRIBUTE_JOB_LIST,
        &job.value, sizeof(job.value), nullptr, nullptr), "assign creation-time Job");
    STARTUPINFOEXW startup{};
    startup.StartupInfo.cb = sizeof(startup);
    startup.lpAttributeList = attrs.list;
    const auto input = work / L"input" / L"fixture.txt";
    const auto output = work / L"output";
    const auto profile = work / L"profile";
    const auto temp = work / L"temp";
    wchar_t windows[MAX_PATH];
    UINT length = GetSystemWindowsDirectoryW(windows, MAX_PATH);
    if (!length || length >= MAX_PATH) throw std::runtime_error("Cannot obtain Windows path");
    std::map<wstring, wstring> variables{
        {L"APPDATA", profile}, {L"LOCALAPPDATA", profile}, {L"PATH", wstring(windows) + L"\\System32"},
        {L"SystemRoot", windows}, {L"TEMP", temp}, {L"TMP", temp}, {L"USERPROFILE", profile}, {L"WINDIR", windows}
    };
    wstring env;
    for (auto& variable : variables) { env += variable.first + L"=" + variable.second; env.push_back(L'\0'); }
    env.push_back(L'\0');
    auto command = quoted(entry) + L" " + quoted(L"-env:UserInstallation=" + fileUri(profile)) +
        L" --headless --quickstart=no --convert-to pdf:writer_pdf_Export --outdir " + quoted(output) + L" " + quoted(input);
    PROCESS_INFORMATION info{};
    ULONGLONG begin = GetTickCount64();
    check(CreateProcessW(entry, command.data(), nullptr, nullptr, FALSE, EXTENDED_STARTUPINFO_PRESENT |
        CREATE_SUSPENDED | CREATE_NO_WINDOW | CREATE_UNICODE_ENVIRONMENT, env.data(), work.c_str(),
        &startup.StartupInfo, &info), "create suspended AppContainer process");
    childExitVerified = false;
    Handle process(info.hProcess), thread(info.hThread);
    try {
        BOOL belongs = FALSE;
        check(IsProcessInJob(process.value, job.value, &belongs), "verify child Job");
        if (!belongs) throw std::runtime_error("Child not in Job");
        Handle token;
        check(OpenProcessToken(process.value, TOKEN_QUERY, &token.value), "query child token");
        auto flag = tokenData(token.value, TokenIsAppContainer);
        auto childSid = tokenData(token.value, TokenAppContainerSid);
        auto caps = tokenData(token.value, TokenCapabilities);
        const auto actualSid = reinterpret_cast<const TOKEN_APPCONTAINER_INFORMATION*>(childSid.data())->TokenAppContainer;
        if (!*reinterpret_cast<const DWORD*>(flag.data()) || !actualSid || !EqualSid(actualSid, sid) ||
            reinterpret_cast<const TOKEN_GROUPS*>(caps.data())->GroupCount != 0)
            throw std::runtime_error("Unexpected AppContainer token");
        log(L"root_pid=" + std::to_wstring(info.dwProcessId) + L" appcontainer_sid=" + sidText(actualSid) +
            L" capabilities=0 job_member=true");
        std::set<ProcessStamp> observed;
        observeJob(job.value, observed);
        verifyBeforeResume();
        ULONGLONG deadline = begin + 30000;
        if (GetTickCount64() >= deadline) throw std::runtime_error("Pre-resume checks exceeded deadline");
        if (ResumeThread(thread.value) != 1) throw std::runtime_error("Unexpected resume count");
        DWORD count;
        while (active(job.value, &count) != 0) {
            if (GetTickCount64() >= deadline) throw std::runtime_error("Job exit not observed within 30 seconds");
            observeJob(job.value, observed);
            Sleep(20);
        }
        if (WaitForSingleObject(process.value, 0) != WAIT_OBJECT_0)
            throw std::runtime_error("Root exit not observed");
        DWORD exitCode;
        check(GetExitCodeProcess(process.value, &exitCode), "get root exit code");
        childExitVerified = true;
        log(L"exit_code=" + std::to_wstring(exitCode) + L" job_total=" + std::to_wstring(count) +
            L" job_active=0 elapsed_ms=" + std::to_wstring(GetTickCount64() - begin));
        if (exitCode != 0 || GetTickCount64() > deadline) throw std::runtime_error("Conversion exited unsuccessfully");
    } catch (...) {
        // Also cover a root whose expected Job membership could not be verified.
        if (WaitForSingleObject(process.value, 0) != WAIT_OBJECT_0) TerminateProcess(process.value, 70);
        check(TerminateJobObject(job.value, 70), "terminate Job");
        DWORD count;
        drain(job.value, GetTickCount64() + 5000, count);
        if (WaitForSingleObject(process.value, 1000) != WAIT_OBJECT_0)
            throw std::runtime_error("Root exit unverified after Job termination");
        childExitVerified = true;
        log(L"failure_job_active=0 job_total=" + std::to_wstring(count));
        throw;
    }
}

int wmain(int argc, wchar_t** argv) {
    try {
        if ((argc != 4 || wstring(argv[1]) != L"run") && (argc != 3 || wstring(argv[1]) != L"cleanup"))
            throw std::runtime_error("Expected run <32 lowercase hex run ID> <approved soffice.bin SHA256> or cleanup <run ID>");
        const bool running = wstring(argv[1]) == L"run";
        wstring id = argv[2];
        if (id.size() != 32 || id.find_first_not_of(L"0123456789abcdef") != wstring::npos)
            throw std::runtime_error("Invalid run ID");
        wstring user = standardUser();
        PWSTR local = nullptr;
        HRESULT hr = SHGetKnownFolderPath(FOLDERID_LocalAppData, KF_FLAG_DONT_VERIFY, nullptr, &local);
        if (FAILED(hr)) fail("resolve LocalAppData", hr);
        std::unique_ptr<wchar_t, TaskMemory> localPath(local);
        fs::path base(local);
        parents(base);
        const wstring name = L"NUC.Gate02." + id;
        const auto root = base / name;
        if (root.native().size() >= 180) throw std::runtime_error("Trial path too long");
        HANDLE mutex = CreateMutexW(nullptr, FALSE, (L"Global\\" + name + L"." + user).c_str());
        Handle lock(mutex);
        check(mutex != nullptr, "create trial mutex");
        DWORD acquisition = WaitForSingleObject(mutex, 0);
        if (acquisition != WAIT_OBJECT_0 && acquisition != WAIT_ABANDONED) throw std::runtime_error("Trial already active");
        const auto work = root / L"work";
        const auto ownership = root / L"owner";
        const auto started = root / L"profile.pending";
        const auto owned = root / L"profile.owned";
        const auto deleting = root / L"profile.deleting";
        const auto cleared = root / L"profile.cleared";
        const auto launchPending = root / L"launch.pending";
        const auto launchDrained = root / L"launch.drained";
        std::string markerText;
        for (wchar_t c : user + L"\n" + id) markerText.push_back(static_cast<char>(c));
        auto cleanProfile = [&]() {
            if (proves(cleared, markerText)) return;
            if (hasFile(cleared) || hasFile(deleting))
                throw std::runtime_error("Profile deletion outcome ambiguous; do not delete by name");
            if (!proves(owned, markerText)) {
                if (hasFile(started)) throw std::runtime_error("Profile creation ownership ambiguous; inspect manually");
                return;
            }
            if (hasFile(launchPending) && !proves(launchDrained, markerText))
                throw std::runtime_error("No recorded process drain; preserve for independent process verification");
            // A crash after this point must not cause a second delete by name in a new process.
            publishState(deleting, markerText);
            HRESULT result = DeleteAppContainerProfile(name.c_str());
            if (result != S_OK) fail("delete owned profile; preserve state", result);
            publishState(cleared, markerText);
            log(L"profile_delete_succeeded name=" + name);
        };
        if (!running) {
            plain(root, true);
            if (owner(root) != user || !proves(ownership, markerText))
                throw std::runtime_error("Trial ownership unverified; preserve residual state");
            if (hasFile(launchPending) && !proves(launchDrained, markerText))
                throw std::runtime_error("Process exit attestation missing; inspect independently before manual cleanup");
            cleanProfile();
            removeTree(root);
            log(L"trial_root_absent=true");
            return 0;
        }
        wstring workerPin = argv[3];
        std::transform(workerPin.begin(), workerPin.end(), workerPin.begin(), [](wchar_t c) { return wchar_t(towupper(c)); });
        if (workerPin.size() != 64 || workerPin.find_first_not_of(L"0123456789ABCDEF") != wstring::npos)
            throw std::runtime_error("Invalid approved worker SHA-256");
        parents(fs::path(entry).parent_path());
        plain(entry, false); plain(worker, false);
        Handle entryFile(CreateFileW(entry, GENERIC_READ, FILE_SHARE_READ, nullptr, OPEN_EXISTING, FILE_FLAG_OPEN_REPARSE_POINT, nullptr));
        check(entryFile.value != INVALID_HANDLE_VALUE, "open entry for pinning");
        Handle workerFile(CreateFileW(worker, GENERIC_READ, FILE_SHARE_READ, nullptr, OPEN_EXISTING, FILE_FLAG_OPEN_REPARSE_POINT, nullptr));
        check(workerFile.value != INVALID_HANDLE_VALUE, "open worker for pinning");
        if (hash(entryFile.value) != entryHash || hash(workerFile.value) != workerPin)
            throw std::runtime_error("LibreOffice binary hash mismatch");
        log(L"run_id=" + id + L" user_sid=" + user + L" root=" + root.native() +
            L" entry_sha256=" + entryHash + L" worker_sha256=" + workerPin);
        const wstring control = L"D:P(A;OICI;FA;;;" + user + L")(A;OICI;FA;;;SY)";
        makeDir(root, control);
        bool profileCreated = false, ownershipRecorded = false, profilePending = false;
        bool launchRecorded = false, childExitVerified = true;
        try {
            verifySecurity(root, control, user, true, false);
            publishState(ownership, markerText);
            publishState(started, markerText);
            profilePending = true;
            PSID sid = nullptr;
            hr = CreateAppContainerProfile(name.c_str(), name.c_str(), L"NUCLEOSOME synthetic conversion", nullptr, 0, &sid);
            std::unique_ptr<void, SidMemory> sidStorage(sid);
            if (hr == HRESULT_FROM_WIN32(ERROR_ALREADY_EXISTS)) {
                profilePending = false;
                throw std::runtime_error("Profile name already exists; existing profile left intact");
            }
            if (hr != S_OK) fail("create trial profile", hr);
            profileCreated = true;
            publishState(owned, markerText);
            ownershipRecorded = true;
            if (!sid || !IsValidSid(sid)) throw std::runtime_error("Invalid AppContainer SID");
            const auto app = sidText(sid);
            PWSTR profilePath = nullptr;
            hr = GetAppContainerFolderPath(app.c_str(), &profilePath);
            std::unique_ptr<wchar_t, TaskMemory> profileStorage(profilePath);
            if (FAILED(hr) || !profilePath) fail("resolve trial profile storage", hr);
            log(L"profile_storage=" + wstring(profilePath));
            const auto grant = [&](const wchar_t* mask, const wchar_t* flags) {
                return L"(A;" + wstring(flags) + L";" + mask + L";;;" + app + L")";
            };
            const auto traversal = control + grant(L"0x20", L"");
            const auto fileControl = L"D:P(A;;FA;;;" + user + L")(A;;FA;;;SY)";
            const auto inputAcl = fileControl + grant(L"0x120089", L"");
            const wstring low = L"S:(ML;OICI;NW;;;LW)";
            const auto outputAcl = control + grant(L"0x1200AB", L"") + grant(L"0x13019F", L"OIIO") + low;
            const auto mutableAcl = control + grant(L"0x1201BF", L"") + grant(L"0x1301BF", L"CIIO") +
                grant(L"0x13019F", L"OIIO") + low;
            setProtectedDacl(root, traversal);
            makeDir(work, traversal);
            makeDir(work / L"input", traversal);
            makeDir(work / L"output", outputAcl);
            makeDir(work / L"profile", mutableAcl);
            makeDir(work / L"temp", mutableAcl);
            auto input = work / L"input" / L"fixture.txt";
            marker(input, fixture);
            setProtectedDacl(input, inputAcl);
            auto verifyBeforeResume = [&]() {
                verifySecurity(root, traversal, user, true, false);
                verifySecurity(work, traversal, user, true, false);
                verifySecurity(work / L"input", traversal, user, true, false);
                verifySecurity(input, inputAcl, user, false, false);
                verifySecurity(work / L"output", outputAcl, user, true, true);
                for (auto sub : {L"profile", L"temp"})
                    verifySecurity(work / sub, mutableAcl, user, true, true);
            };
            verifyBeforeResume();
            publishState(launchPending, markerText);
            launchRecorded = true;
            convert(work, sid, childExitVerified, verifyBeforeResume);
            publishState(launchDrained, markerText);
            if (!proves(input, fixture)) throw std::runtime_error("Synthetic input was modified");
            auto pdf = work / L"output" / L"fixture.pdf";
            plain(pdf, false);
            Handle sourcePdf(CreateFileW(pdf.c_str(), GENERIC_READ, FILE_SHARE_READ, nullptr,
                OPEN_EXISTING, FILE_FLAG_OPEN_REPARSE_POINT, nullptr));
            check(sourcePdf.value != INVALID_HANDLE_VALUE, "open candidate PDF");
            BY_HANDLE_FILE_INFORMATION fileInfo{};
            check(GetFileInformationByHandle(sourcePdf.value, &fileInfo), "query candidate file");
            if (fileInfo.nNumberOfLinks != 1 || (fileInfo.dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT))
                throw std::runtime_error("Candidate PDF is linked");
            LARGE_INTEGER size{};
            check(GetFileSizeEx(sourcePdf.value, &size), "read candidate size");
            auto bytes = size.QuadPart;
            if (bytes < 8 || bytes > 10 * 1024 * 1024) throw std::runtime_error("Output size outside trial bounds");
            std::string candidate(static_cast<size_t>(bytes), '\0');
            DWORD read = 0;
            check(ReadFile(sourcePdf.value, candidate.data(), static_cast<DWORD>(bytes), &read, nullptr), "read candidate output");
            if (read != bytes || candidate.compare(0, 5, "%PDF-") != 0)
                throw std::runtime_error("Output lacks PDF header");
            marker(root / L"candidate.pdf", candidate);
            Handle pdfFile(CreateFileW((root / L"candidate.pdf").c_str(), GENERIC_READ, FILE_SHARE_READ,
                nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr));
            check(pdfFile.value != INVALID_HANDLE_VALUE, "open evidence PDF");
            log(L"candidate_bytes=" + std::to_wstring(bytes) + L" candidate_sha256=" + hash(pdfFile.value));
            CloseHandle(sourcePdf.value);
            sourcePdf.value = nullptr;
            cleanProfile();
            removeTree(work);
            log(L"CANDIDATE_ONLY review PDF, process evidence and rollback; use cleanup after archiving");
            return 0;
        } catch (...) {
            if (!childExitVerified) {
                log(L"Child exit unverified: preserve root; verify process state before cleanup");
                throw;
            }
            if (profileCreated) {
                if (ownershipRecorded) {
                    if (launchRecorded && !proves(launchDrained, markerText))
                        publishState(launchDrained, markerText);
                    cleanProfile();
                } else {
                    // This process observed S_OK and has not attempted a launch.
                    // A later process with only profile.pending must never use this branch.
                    if (hasFile(owned) || launchRecorded) throw std::runtime_error("Profile ownership state ambiguous");
                    HRESULT result = DeleteAppContainerProfile(name.c_str());
                    if (result != S_OK) fail("rollback after ownership publication failure; preserve root", result);
                    publishState(cleared, markerText);
                    log(L"profile_delete_succeeded after ownership publication failure name=" + name);
                }
            } else if (profilePending) {
                log(L"Profile ownership uncertain: preserve root and review with same user");
                throw;
            }
            removeTree(root);
            log(L"failed_trial_root_absent=true");
            throw;
        }
    } catch (const std::exception& e) {
        std::cerr << "FAIL: " << e.what() << std::endl;
        return 1;
    }
}
