#include <jni.h>
#include <dirent.h>
#include <unistd.h>
#include <arpa/inet.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <sys/select.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <errno.h>
#include "guard_strings.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "guard_crypto.h"
#include "guard_material.h"
#include "guard_wb.h"
// 实现在 guard_cipher.cpp（不参与混淆）
extern "C" bool kpDecryptGcm(const unsigned char *key, int keyLength, const unsigned char *iv, int ivLength,
                             const unsigned char *aad, size_t aadLength, const unsigned char *ciphertext,
                             size_t length, unsigned char *plain);
#include "guard_vm.h"

// The certificate pin and the three key segments exist only as masked fragments; nothing here is a
// usable string, and the master is rebuilt from the certificate the running APK actually carries.
namespace {

static_assert(kp_guard::rsa::kMaxLimbs * 32 >= 4096);
__attribute__((used, retain)) const char guardRsaCapability[] = "kp-guard-rsa4096-v1";

// TV 单独包包名带 .tv 后缀，构建时由 -DKOREPLAY_TV_PACKAGE 区分；手机包保持原样。
#ifdef KOREPLAY_TV_PACKAGE
const char *kPackageName = "com.yingshiche.mobile.tv";
#else
const char *kPackageName = "com.yingshiche.mobile";
#endif
const int kFragmentSize = 4;

unsigned char xtime(unsigned char value) {
    return (unsigned char) ((value << 1) ^ ((value & 0x80) ? 0x1b : 0));
}

unsigned char multiply(unsigned char left, unsigned char right) {
    unsigned char result = 0;
    unsigned char a = left;
    unsigned char b = right;
    for (int i = 0; i < 8; ++i) {
        if (b & 1) result ^= a;
        a = xtime(a);
        b >>= 1;
    }
    return result;
}

unsigned char tableByte(const kp_guard::wb::Table &table, unsigned char value) {
    return (unsigned char) (table.data[value] ^ table.mask);
}

/** AES-128 decryption with the round keys absorbed into the tables. */
// 表在文件里是密文：首次使用时解到匿名内存，随后改成只读，磁盘和静态分析都看不到明文表
const kp_guard::wb::Table *wbTables() {
    static const kp_guard::wb::Table *decoded = nullptr;
    static bool attempted = false;
    if (decoded != nullptr) return decoded;
    if (attempted) return nullptr;
    attempted = true;
    const size_t bytes = sizeof(kp_guard::wb::tablesBlob);
    void *region = mmap(nullptr, bytes, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (region == MAP_FAILED) return nullptr;
    const unsigned char *source = kp_guard::wb::tablesBlob;
    unsigned char *target = static_cast<unsigned char *>(region);
    for (size_t index = 0; index < bytes; ++index) {
        target[index] = static_cast<unsigned char>(
            source[index] ^ kp_guard::wb::sealed[index % 32] ^ ((index * 0x1D) & 0xFF));
    }
    mprotect(region, bytes, PROT_READ);
    decoded = static_cast<const kp_guard::wb::Table *>(region);
    return decoded;
}

void whiteBoxBlock(const unsigned char *input, unsigned char *out) {
    const kp_guard::wb::Table *tables = wbTables();
    if (tables == nullptr) {
        memset(out, 0, 16);
        return;
    }
    unsigned char state[16];
    for (int i = 0; i < 16; ++i) state[i] = tableByte(tables[i], input[i]);
    for (int step = 1; step <= 10; ++step) {
        unsigned char shifted[16];
        for (int row = 0; row < 4; ++row) {
            for (int column = 0; column < 4; ++column) {
                shifted[column * 4 + row] = state[((column - row + 4) % 4) * 4 + row];
            }
        }
        unsigned char mixed[16];
        for (int i = 0; i < 16; ++i) mixed[i] = tableByte(tables[step * 16 + i], shifted[i]);
        if (step == 10) {
            memcpy(out, mixed, 16);
            return;
        }
        for (int column = 0; column < 4; ++column) {
            unsigned char *b = mixed + column * 4;
            state[column * 4 + 0] = (unsigned char) (multiply(b[0], 14) ^ multiply(b[1], 11) ^ multiply(b[2], 13) ^ multiply(b[3], 9));
            state[column * 4 + 1] = (unsigned char) (multiply(b[0], 9) ^ multiply(b[1], 14) ^ multiply(b[2], 11) ^ multiply(b[3], 13));
            state[column * 4 + 2] = (unsigned char) (multiply(b[0], 13) ^ multiply(b[1], 9) ^ multiply(b[2], 14) ^ multiply(b[3], 11));
            state[column * 4 + 3] = (unsigned char) (multiply(b[0], 11) ^ multiply(b[1], 13) ^ multiply(b[2], 9) ^ multiply(b[3], 14));
        }
    }
}

void restore(const kp_guard::Fragment *fragments, int count, unsigned char *out) {
    for (int i = 0; i < count; ++i) {
        for (int b = 0; b < kFragmentSize; ++b) {
            out[i * kFragmentSize + b] = (unsigned char) (fragments[i].data[b] ^ fragments[i].mask[b]);
        }
    }
}

bool sha256(JNIEnv *env, const unsigned char *data, jint length, unsigned char *out32) {
    jclass digestClass = env->FindClass("java/security/MessageDigest");
    if (!digestClass) return false;
    jmethodID getDigest = env->GetStaticMethodID(digestClass, "getInstance", "(Ljava/lang/String;)Ljava/security/MessageDigest;");
    jmethodID update = env->GetMethodID(digestClass, "update", "([B)V");
    jmethodID callDigest = env->GetMethodID(digestClass, "digest", "()[B");
    if (!getDigest || !update || !callDigest) return false;
    jstring name = env->NewStringUTF("SHA-256");
    jobject digest = env->CallStaticObjectMethod(digestClass, getDigest, name);
    env->DeleteLocalRef(name);
    if (env->ExceptionCheck() || !digest) return false;
    jbyteArray input = env->NewByteArray(length);
    if (!input) return false;
    env->SetByteArrayRegion(input, 0, length, reinterpret_cast<const jbyte *>(data));
    env->CallVoidMethod(digest, update, input);
    env->DeleteLocalRef(input);
    if (env->ExceptionCheck()) return false;
    auto result = static_cast<jbyteArray>(env->CallObjectMethod(digest, callDigest));
    if (env->ExceptionCheck() || !result || env->GetArrayLength(result) != 32) return false;
    env->GetByteArrayRegion(result, 0, 32, reinterpret_cast<jbyte *>(out32));
    env->DeleteLocalRef(result);
    return !env->ExceptionCheck();
}

bool hmacSha256(JNIEnv *env, const unsigned char *key, int keyLength, const unsigned char *data, int dataLength,
                unsigned char *out32) {
    unsigned char block[64];
    memset(block, 0, sizeof(block));
    memcpy(block, key, keyLength > 64 ? 64 : (size_t) keyLength);
    unsigned char scratch[64 + 4096];
    if (dataLength > 4096) return false;
    for (int i = 0; i < 64; ++i) scratch[i] = (unsigned char) (block[i] ^ 0x36);
    memcpy(scratch + 64, data, dataLength);
    unsigned char inner[32];
    if (!sha256(env, scratch, 64 + dataLength, inner)) return false;
    for (int i = 0; i < 64; ++i) scratch[i] = (unsigned char) (block[i] ^ 0x5c);
    memcpy(scratch + 64, inner, 32);
    return sha256(env, scratch, 96, out32);
}

// Reads the signing certificate through the framework, so a caller cannot supply its own digest.
bool certificateDigest(JNIEnv *env, jobject context, unsigned char *out32) {
    jclass contextClass = env->FindClass("android/content/Context");
    if (!contextClass) return false;
    jmethodID getName = env->GetMethodID(contextClass, "getPackageName", "()Ljava/lang/String;");
    jmethodID getManager = env->GetMethodID(contextClass, "getPackageManager", "()Landroid/content/pm/PackageManager;");
    if (!getName || !getManager) return false;
    auto name = static_cast<jstring>(env->CallObjectMethod(context, getName));
    if (env->ExceptionCheck() || !name) return false;
    const char *packageName = env->GetStringUTFChars(name, nullptr);
    if (!packageName) return false;
    bool nameMatches = strcmp(packageName, kPackageName) == 0;
    env->ReleaseStringUTFChars(name, packageName);
    if (!nameMatches) return false;
    jobject manager = env->CallObjectMethod(context, getManager);
    if (env->ExceptionCheck() || !manager) return false;
    jclass managerClass = env->FindClass("android/content/pm/PackageManager");
    // GET_SIGNATURES also works on API 26/27, and is sufficient for the pinned single issuer.
    jmethodID getInfo = env->GetMethodID(managerClass, "getPackageInfo", "(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;");
    if (!getInfo) return false;
    jobject info = env->CallObjectMethod(manager, getInfo, name, 64);
    if (env->ExceptionCheck() || !info) return false;
    jclass infoClass = env->FindClass("android/content/pm/PackageInfo");
    jfieldID signaturesField = env->GetFieldID(infoClass, "signatures", "[Landroid/content/pm/Signature;");
    if (!signaturesField) return false;
    auto signatures = static_cast<jobjectArray>(env->GetObjectField(info, signaturesField));
    if (!signatures || env->GetArrayLength(signatures) != 1) return false;
    jobject signature = env->GetObjectArrayElement(signatures, 0);
    jclass signatureClass = env->FindClass("android/content/pm/Signature");
    jmethodID toBytes = env->GetMethodID(signatureClass, "toByteArray", "()[B");
    if (!toBytes) return false;
    auto encoded = static_cast<jbyteArray>(env->CallObjectMethod(signature, toBytes));
    if (env->ExceptionCheck() || !encoded) return false;
    jsize size = env->GetArrayLength(encoded);
    if (size <= 0 || size > 4096) return false;
    unsigned char certificate[4096];
    env->GetByteArrayRegion(encoded, 0, size, reinterpret_cast<jbyte *>(certificate));
    return sha256(env, certificate, size, out32);
}

bool issuerMatches(JNIEnv *env, jobject context) {
    unsigned char expected[32];
    unsigned char actual[32];
    restore(kp_guard::pin, 8, expected);
    bool matched = certificateDigest(env, context, actual) && memcmp(expected, actual, 32) == 0;
    memset(expected, 0, sizeof(expected));
    memset(actual, 0, sizeof(actual));
    return matched;
}

bool deriveMaster(JNIEnv *env, jobject context, unsigned char *master32) {
    unsigned char certificate[32];
    unsigned char material[128];
    if (!certificateDigest(env, context, certificate)) return false;
    restore(kp_guard::segmentA, 8, material);
    restore(kp_guard::segmentB, 8, material + 32);
    whiteBoxBlock(kp_guard::wb::sealed, material + 64);
    whiteBoxBlock(kp_guard::wb::sealed + 16, material + 80);
    memcpy(material + 96, certificate, 32);
    bool ok = sha256(env, material, 128, master32);
    memset(material, 0, sizeof(material));
    memset(certificate, 0, sizeof(certificate));
    return ok;
}

bool digestAppearsIn(JNIEnv *env, jbyteArray manifest, const char *value) {
    jsize length = env->GetArrayLength(manifest);
    jsize valueLength = (jsize) strlen(value);
    if (valueLength < 32 || length < valueLength) return false;
    unsigned char *bytes = new unsigned char[length];
    env->GetByteArrayRegion(manifest, 0, length, reinterpret_cast<jbyte *>(bytes));
    bool found = false;
    for (jsize i = 0; i + valueLength <= length && !found; ++i) {
        found = memcmp(bytes + i, value, valueLength) == 0;
    }
    delete[] bytes;
    return found;
}

// 探针字面量都来自打散表，运行期才还原到栈上
inline bool matchMasked(const char *haystack, const kp_strings::Masked &masked) {
    char needle[48];
    kp_strings::reveal(masked, needle);
    bool hit = strstr(haystack, needle) != nullptr;
    memset(needle, 0, sizeof(needle));
    return hit;
}

int tracedByDebugger() {
    char path[32];
    char field[16];
    kp_strings::reveal(kp_strings::statusPath, path);
    kp_strings::reveal(kp_strings::tracerField, field);
    FILE *status = fopen(path, "r");
    if (!status) return 0;
    char line[256];
    int traced = 0;
    const size_t width = strlen(field);
    while (fgets(line, sizeof(line), status)) {
        if (strncmp(line, field, width) == 0) {
            traced = atoi(line + width) != 0;
            break;
        }
    }
    memset(field, 0, sizeof(field));
    fclose(status);
    return traced;
}

int injectedLibrary() {
    char path[32];
    kp_strings::reveal(kp_strings::mapsPath, path);
    FILE *maps = fopen(path, "r");
    if (!maps) return 0;
    char line[512];
    int found = 0;
    const int count = static_cast<int>(sizeof(kp_strings::libNeedles) / sizeof(kp_strings::libNeedles[0]));
    while (!found && fgets(line, sizeof(line), maps)) {
        for (int index = 0; index < count && !found; ++index) {
            found = matchMasked(line, *kp_strings::libNeedles[index]) ? 1 : 0;
        }
    }
    fclose(maps);
    return found;
}

int injectedThread() {
    char dir[32];
    char format[40];
    kp_strings::reveal(kp_strings::taskDir, dir);
    kp_strings::reveal(kp_strings::taskComm, format);
    DIR *tasks = opendir(dir);
    if (!tasks) return 0;
    int found = 0;
    struct dirent *entry;
    while (!found && (entry = readdir(tasks)) != nullptr) {
        if (entry->d_name[0] == '.') continue;
        char path[128];
        snprintf(path, sizeof(path), format, entry->d_name);
        FILE *comm = fopen(path, "r");
        if (!comm) continue;
        char name[64];
        if (fgets(name, sizeof(name), comm)) {
            const int count = static_cast<int>(sizeof(kp_strings::threadNeedles) / sizeof(kp_strings::threadNeedles[0]));
            for (int index = 0; index < count && !found; ++index) {
                found = matchMasked(name, *kp_strings::threadNeedles[index]) ? 1 : 0;
            }
        }
        fclose(comm);
    }
    closedir(tasks);
    return found;
}

jobject boxBoolean(JNIEnv *env, bool value) {
    jclass booleanClass = env->FindClass("java/lang/Boolean");
    if (!booleanClass) return nullptr;
    jmethodID valueOf = env->GetStaticMethodID(booleanClass, "valueOf", "(Z)Ljava/lang/Boolean;");
    if (!valueOf) return nullptr;
    return env->CallStaticObjectMethod(booleanClass, valueOf, value ? JNI_TRUE : JNI_FALSE);
}

// Both the predicate and the opcode mapping run from bytecode, so the control flow an analyst sees
// in this file is an interpreter loop rather than the real decision.
const unsigned char kOpaqueProgram[] = {kp_guard::vm::kPush, 7, kp_guard::vm::kDup, kp_guard::vm::kMul,
                                        kp_guard::vm::kPush, 7, kp_guard::vm::kRem, kp_guard::vm::kPush, 0,
                                        kp_guard::vm::kEq, kp_guard::vm::kHalt};
const unsigned char kTwistProgram[] = {kp_guard::vm::kLoad, 0, kp_guard::vm::kPush, 0x5a, kp_guard::vm::kXor,
                                       kp_guard::vm::kHalt};

bool opaquelyTrue() {
    int output[2] = {0, 0};
    if (kp_guard::vm::run(kOpaqueProgram, nullptr, 0, output, 1) != 1) return false;
    return output[0] == 1;
}

int twistOpcode(int op) {
    int input[1] = {op};
    int output[1] = {-1};
    if (kp_guard::vm::run(kTwistProgram, input, 1, output, 1) != 1) return -1;
    return output[0];
}

// frida-server listens on 27042 by default; a connection that completes says an agent is live.
int agentPort() {
    int handle = socket(AF_INET, SOCK_STREAM, 0);
    if (handle < 0) return 0;
    sockaddr_in address;
    memset(&address, 0, sizeof(address));
    address.sin_family = AF_INET;
    address.sin_port = htons(27042);
    address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    fcntl(handle, F_SETFL, O_NONBLOCK);
    int status = connect(handle, reinterpret_cast<sockaddr *>(&address), sizeof(address));
    int detected = status == 0 ? 1 : 0;
    if (status != 0 && errno == EINPROGRESS) {
        fd_set writable;
        FD_ZERO(&writable);
        FD_SET(handle, &writable);
        timeval timeout;
        timeout.tv_sec = 0;
        timeout.tv_usec = 20000;
        if (select(handle + 1, nullptr, &writable, nullptr, &timeout) > 0) {
            int error = 0;
            socklen_t length = sizeof(error);
            if (getsockopt(handle, SOL_SOCKET, SO_ERROR, &error, &length) == 0 && error == 0) detected = 1;
        }
    }
    close(handle);
    return detected;
}

// A preloaded library is how gadget-style agents attach without a server.
int preloadedLibrary() {
    char name[16];
    kp_strings::reveal(kp_strings::preloadVar, name);
    const char *value = getenv(name);
    memset(name, 0, sizeof(name));
    return value != nullptr && value[0] != '\0' ? 1 : 0;
}

/** Silent by design: a hostile environment simply stops producing keys. */
bool analysisClean() {
    static int state = -1;
    if (state >= 0) return state == 1;
    // 每项都求值再加权，短路分支被改掉也还有别的项把关
    int hits = tracedByDebugger();
    hits += injectedLibrary();
    hits += injectedThread();
    hits += agentPort();
    hits += preloadedLibrary();
    int material = KOREPLAY_GUARD_MATERIAL;
    int hostile = ((hits != 0) | (material == 0)) & 1;
    state = hostile == 0 ? 1 : 0;
    return state == 1;
}

bool verifyPluginSignature(JNIEnv *env, jbyteArray core, jbyteArray signature) {
    if (kp_guard::modulusLength < 256 || kp_guard::modulusLength > kp_guard::rsa::kMaxLimbs * 4 || !core || !signature) return false;
    jsize coreLength = env->GetArrayLength(core);
    jsize signatureLength = env->GetArrayLength(signature);
    if (coreLength <= 0 || signatureLength != kp_guard::modulusLength) return false;
    if (coreLength > 8 << 20) return false;
    unsigned char modulus[kp_guard::rsa::kMaxLimbs * 4];
    unsigned char sig[kp_guard::rsa::kMaxLimbs * 4];
    unsigned char *coreBytes = new unsigned char[coreLength];
    restore(kp_guard::modulus, kp_guard::modulusLength / kFragmentSize, modulus);
    env->GetByteArrayRegion(signature, 0, signatureLength, reinterpret_cast<jbyte *>(sig));
    env->GetByteArrayRegion(core, 0, coreLength, reinterpret_cast<jbyte *>(coreBytes));
    unsigned char digest[32];
    bool verified = sha256(env, coreBytes, coreLength, digest)
        && kp_guard::verifyRsaSignature(modulus, kp_guard::modulusLength, kp_guard::exponent, sig, signatureLength, digest);
    memset(modulus, 0, sizeof(modulus));
    memset(coreBytes, 0, coreLength);
    delete[] coreBytes;
    memset(digest, 0, sizeof(digest));
    return verified;
}

}

// Per-plugin key: only a payload whose signed manifest verifies against the pinned release key
// can produce one, so removing the checks above does not make a modified plugin decryptable.
jbyteArray derivePluginKey(JNIEnv *env, jobject context, jstring pluginId, jstring abi, jstring plainSha256,
                           jbyteArray manifest, jbyteArray signature) {
    jbyteArray result = nullptr;
    do {
        if (!pluginId || !abi || !plainSha256 || !manifest || !signature) break;
        if (!verifyPluginSignature(env, manifest, signature)) break;

        const char *plain = env->GetStringUTFChars(plainSha256, nullptr);
        if (!plain) break;
        bool bound = digestAppearsIn(env, manifest, plain);
        env->ReleaseStringUTFChars(plainSha256, plain);
        if (!bound) break;

        char label[192];
        int labelLength = 0;
        char prefix[16];
        kp_strings::reveal(kp_strings::keyLabel, prefix);
        for (const char *c = prefix; *c && labelLength < 32; ++c) label[labelLength++] = *c;
        const char *id = env->GetStringUTFChars(pluginId, nullptr);
        if (!id) break;
        for (const char *c = id; *c && labelLength < 96; ++c) label[labelLength++] = *c;
        env->ReleaseStringUTFChars(pluginId, id);
        label[labelLength++] = '|';
        const char *abiName = env->GetStringUTFChars(abi, nullptr);
        if (!abiName) break;
        for (const char *c = abiName; *c && labelLength < 120; ++c) label[labelLength++] = *c;
        env->ReleaseStringUTFChars(abi, abiName);
        label[labelLength++] = '|';
        const char *plainAgain = env->GetStringUTFChars(plainSha256, nullptr);
        if (!plainAgain) break;
        for (const char *c = plainAgain; *c && labelLength < 187; ++c) label[labelLength++] = *c;
        env->ReleaseStringUTFChars(plainSha256, plainAgain);

        unsigned char master[32];
        if (!deriveMaster(env, context, master)) break;
        unsigned char key[32];
        bool derived = hmacSha256(env, master, 32, reinterpret_cast<const unsigned char *>(label), labelLength, key);
        memset(master, 0, sizeof(master));
        memset(label, 0, sizeof(label));
        if (derived) {
            result = env->NewByteArray(32);
            if (result) env->SetByteArrayRegion(result, 0, 32, reinterpret_cast<const jbyte *>(key));
        }
        memset(key, 0, sizeof(key));
    } while (false);
    if (env->ExceptionCheck()) env->ExceptionClear();
    return result;
}

// One entry point: no per-function symbols exist for a hooking tool to enumerate.
extern "C" JNIEXPORT jobject JNICALL
Java_com_github_tvbox_osc_mobile_security_NativeIdentity_z(JNIEnv *env, jobject, jint op, jobject a, jobject b,
                                                          jobject c, jobject d) {
    if (env->PushLocalFrame(64) != JNI_OK) return nullptr;
    jobject result = nullptr;
    const int twisted = twistOpcode(op);
    do {
        if (!opaquelyTrue() || !analysisClean()) break;
        if (twisted == 0x5a) {
            result = boxBoolean(env, issuerMatches(env, a));
            break;
        }
        jobject context = a;
        if (!context || !issuerMatches(env, context)) break;
        if (op == 1) {
            result = boxBoolean(env, true);
        } else if (twisted == 0x59) {
            unsigned char master[32];
            if (!deriveMaster(env, context, master)) break;
            unsigned char identifier[32];
            bool hashed = sha256(env, master, 32, identifier);
            memset(master, 0, sizeof(master));
            if (!hashed) break;
            auto bytes = env->NewByteArray(32);
            if (bytes) {
                env->SetByteArrayRegion(bytes, 0, 32, reinterpret_cast<const jbyte *>(identifier));
                result = bytes;
            }
            memset(identifier, 0, sizeof(identifier));
        } else if (twisted == 0x5e) {
            auto labels = static_cast<jobjectArray>(b);
            auto manifest = static_cast<jbyteArray>(c);
            auto signature = static_cast<jbyteArray>(d);
            if (!labels || env->GetArrayLength(labels) != 7 || !manifest || !signature) break;
            auto pluginId = static_cast<jstring>(env->GetObjectArrayElement(labels, 0));
            auto abi = static_cast<jstring>(env->GetObjectArrayElement(labels, 1));
            auto plainSha256 = static_cast<jstring>(env->GetObjectArrayElement(labels, 2));
            auto ivBytes = static_cast<jbyteArray>(env->GetObjectArrayElement(labels, 3));
            auto sealedBytes = static_cast<jbyteArray>(env->GetObjectArrayElement(labels, 4));
            auto aadText = static_cast<jstring>(env->GetObjectArrayElement(labels, 5));
            auto targetText = static_cast<jstring>(env->GetObjectArrayElement(labels, 6));
            if (!ivBytes || !sealedBytes || !aadText || !targetText) break;
            if (env->GetArrayLength(ivBytes) != 12) break;
            jsize sealedLength = env->GetArrayLength(sealedBytes);
            if (sealedLength <= 16) break;
            unsigned char iv[12];
            env->GetByteArrayRegion(ivBytes, 0, 12, reinterpret_cast<jbyte *>(iv));
            auto sealedCopy = new unsigned char[sealedLength];
            env->GetByteArrayRegion(sealedBytes, 0, sealedLength, reinterpret_cast<jbyte *>(sealedCopy));
            const char *aad = env->GetStringUTFChars(aadText, nullptr);
            if (!aad) {
                delete[] sealedCopy;
                break;
            }
            jsize aadLength = env->GetStringUTFLength(aadText);
            jbyteArray key = derivePluginKey(env, context, pluginId, abi, plainSha256, manifest, signature);
            if (key && env->GetArrayLength(key) == 32) {
                unsigned char rawKey[32];
                env->GetByteArrayRegion(key, 0, 32, reinterpret_cast<jbyte *>(rawKey));
                jsize plainLength = sealedLength - 16;
                auto plain = new unsigned char[plainLength];
                bool ok = kpDecryptGcm(rawKey, 32, iv, 12,
                                                    reinterpret_cast<const unsigned char *>(aad), (size_t) aadLength,
                                                    sealedCopy, (size_t) plainLength, plain);
                memset(rawKey, 0, sizeof(rawKey));
                if (ok) {
                    // The plaintext never crosses the JNI boundary: only the staged path does.
                    const char *target = env->GetStringUTFChars(targetText, nullptr);
                    if (target) {
                        FILE *handle = fopen(target, "wb");
                        if (handle) {
                            bool written = fwrite(plain, 1, (size_t) plainLength, handle) == (size_t) plainLength
                                && fflush(handle) == 0;
                            fclose(handle);
                            if (!written) {
                                remove(target);
                            } else {
                                result = env->NewStringUTF(target);
                            }
                        }
                        env->ReleaseStringUTFChars(targetText, target);
                    }
                }
                memset(plain, 0, plainLength);
                delete[] plain;
            }
            delete[] sealedCopy;
            env->ReleaseStringUTFChars(aadText, aad);
        } else if (twisted == 0x5d) {
            // Validation token: binds the manifest digest to the plugin key generation, so an unchanged
            // package can skip the RSA check on the next launch without weakening the gate.
            auto labels = static_cast<jobjectArray>(b);
            if (!labels || env->GetArrayLength(labels) != 3) break;
            auto pluginId = static_cast<jstring>(env->GetObjectArrayElement(labels, 0));
            auto abi = static_cast<jstring>(env->GetObjectArrayElement(labels, 1));
            auto manifestSha = static_cast<jstring>(env->GetObjectArrayElement(labels, 2));
            if (!pluginId || !abi || !manifestSha) break;
            const char *id = env->GetStringUTFChars(pluginId, nullptr);
            const char *abiName = env->GetStringUTFChars(abi, nullptr);
            const char *digest = env->GetStringUTFChars(manifestSha, nullptr);
            if (id && abiName && digest) {
                char label[192];
                int length = 0;
                char prefix[16];
                kp_strings::reveal(kp_strings::tokenLabel, prefix);
                for (const char *c = prefix; *c && length < 32; ++c) label[length++] = *c;
                for (const char *c = id; *c && length < 96; ++c) label[length++] = *c;
                label[length++] = '|';
                for (const char *c = abiName; *c && length < 120; ++c) label[length++] = *c;
                label[length++] = '|';
                for (const char *c = digest; *c && length < 187; ++c) label[length++] = *c;
                unsigned char master[32];
                if (deriveMaster(env, context, master)) {
                    unsigned char token[32];
                    if (hmacSha256(env, master, 32, reinterpret_cast<const unsigned char *>(label), length, token)) {
                        auto bytes = env->NewByteArray(32);
                        if (bytes) {
                            env->SetByteArrayRegion(bytes, 0, 32, reinterpret_cast<const jbyte *>(token));
                            result = bytes;
                        }
                    }
                    memset(master, 0, sizeof(master));
                    memset(token, 0, sizeof(token));
                }
            }
            if (id) env->ReleaseStringUTFChars(pluginId, id);
            if (abiName) env->ReleaseStringUTFChars(abi, abiName);
            if (digest) env->ReleaseStringUTFChars(manifestSha, digest);
        } else if (twisted == 0x5c) {
            // 界面入口类名只在 native 里以密文存在
            const size_t length = sizeof(kp_guard::wb::uiEntry);
            char name[128];
            for (size_t index = 0; index < length && index < sizeof(name) - 1; ++index) {
                name[index] = static_cast<char>(kp_guard::wb::uiEntry[index]
                    ^ kp_guard::wb::sealed[index % 32] ^ ((index * 0x1D) & 0xFF));
            }
            name[length < sizeof(name) ? length : sizeof(name) - 1] = 0;
            if (name[0] != 0) result = env->NewStringUTF(name);
            memset(name, 0, sizeof(name));
        } else if (twisted == 0x58) {
            auto labels = static_cast<jobjectArray>(b);
            auto manifest = static_cast<jbyteArray>(c);
            auto signature = static_cast<jbyteArray>(d);
            if (!labels || env->GetArrayLength(labels) != 3 || !manifest || !signature) break;
            auto pluginId = static_cast<jstring>(env->GetObjectArrayElement(labels, 0));
            auto abi = static_cast<jstring>(env->GetObjectArrayElement(labels, 1));
            auto plainSha256 = static_cast<jstring>(env->GetObjectArrayElement(labels, 2));
            result = derivePluginKey(env, context, pluginId, abi, plainSha256, manifest, signature);
        }
    } while (false);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        result = nullptr;
    }
    // Keep the returned object alive in the caller's frame while releasing temporary references.
    return env->PopLocalFrame(result);
}
