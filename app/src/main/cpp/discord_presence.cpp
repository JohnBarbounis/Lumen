#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <chrono>
#include <cstdlib>
#include <cstdint>
#include <memory>
#include <optional>
#include <string>
#include <utility>
#include <vector>

#define DISCORDPP_IMPLEMENTATION
#include <discordpp.h>

namespace {

constexpr char kTag[] = "LumenDiscord";
constexpr char kConnectionError[] = "Discord couldn't connect. Check your connection and try again.";
std::unique_ptr<discordpp::Client> client;
JavaVM* javaVm = nullptr;
jobject callbackTarget = nullptr;
jmethodID tokensUpdatedCallback = nullptr;
jmethodID readyCallback = nullptr;
jmethodID friendsCallback = nullptr;
jmethodID messageSummariesCallback = nullptr;
jmethodID messagesLoadedCallback = nullptr;
jmethodID messageReceivedCallback = nullptr;
jmethodID messageSentCallback = nullptr;
jmethodID messageFailureCallback = nullptr;
jmethodID failureCallback = nullptr;
uint64_t applicationId = 0;
std::string accessToken;
std::string refreshToken;
bool connected = false;
bool connecting = false;
bool refreshing = false;
bool startupRefreshAttempted = false;
uint64_t sessionGeneration = 0;

std::string fromJava(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (chars == nullptr) return {};
    const auto length = env->GetStringLength(value);
    std::string result;
    result.reserve(static_cast<size_t>(length) * 3);
    for (jsize index = 0; index < length; ++index) {
        uint32_t codePoint = chars[index];
        if (codePoint >= 0xd800 && codePoint <= 0xdbff) {
            if (index + 1 < length && chars[index + 1] >= 0xdc00 && chars[index + 1] <= 0xdfff) {
                codePoint = 0x10000 + ((codePoint - 0xd800) << 10) + (chars[++index] - 0xdc00);
            } else {
                codePoint = 0xfffd;
            }
        } else if (codePoint >= 0xdc00 && codePoint <= 0xdfff) {
            codePoint = 0xfffd;
        }
        if (codePoint < 0x80) {
            result += static_cast<char>(codePoint);
        } else if (codePoint < 0x800) {
            result += static_cast<char>(0xc0 | (codePoint >> 6));
            result += static_cast<char>(0x80 | (codePoint & 0x3f));
        } else if (codePoint < 0x10000) {
            result += static_cast<char>(0xe0 | (codePoint >> 12));
            result += static_cast<char>(0x80 | ((codePoint >> 6) & 0x3f));
            result += static_cast<char>(0x80 | (codePoint & 0x3f));
        } else {
            result += static_cast<char>(0xf0 | (codePoint >> 18));
            result += static_cast<char>(0x80 | ((codePoint >> 12) & 0x3f));
            result += static_cast<char>(0x80 | ((codePoint >> 6) & 0x3f));
            result += static_cast<char>(0x80 | (codePoint & 0x3f));
        }
    }
    env->ReleaseStringChars(value, chars);
    return result;
}

std::string toJsonString(const std::string& value) {
    std::string result = "\"";
    for (const unsigned char character : value) {
        switch (character) {
            case '"': result += "\\\""; break;
            case '\\': result += "\\\\"; break;
            case '\b': result += "\\b"; break;
            case '\f': result += "\\f"; break;
            case '\n': result += "\\n"; break;
            case '\r': result += "\\r"; break;
            case '\t': result += "\\t"; break;
            default:
                if (character < 0x20) {
                    constexpr char hex[] = "0123456789abcdef";
                    result += "\\u00";
                    result += hex[character >> 4];
                    result += hex[character & 0x0f];
                } else {
                    result += static_cast<char>(character);
                }
        }
    }
    result += '"';
    return result;
}

std::string optionalJsonString(const std::optional<std::string>& value) {
    return value.has_value() ? toJsonString(*value) : "null";
}

jstring newJavaString(JNIEnv* env, const std::string& value) {
    std::vector<jchar> utf16;
    for (size_t index = 0; index < value.size();) {
        const auto first = static_cast<unsigned char>(value[index]);
        uint32_t codePoint = 0xfffd;
        size_t length = 1;
        if (first < 0x80) {
            codePoint = first;
        } else if ((first & 0xe0) == 0xc0 && index + 1 < value.size()) {
            const auto next = static_cast<unsigned char>(value[index + 1]);
            if ((next & 0xc0) == 0x80) {
                codePoint = ((first & 0x1f) << 6) | (next & 0x3f);
                length = 2;
            }
        } else if ((first & 0xf0) == 0xe0 && index + 2 < value.size()) {
            const auto second = static_cast<unsigned char>(value[index + 1]);
            const auto third = static_cast<unsigned char>(value[index + 2]);
            if ((second & 0xc0) == 0x80 && (third & 0xc0) == 0x80) {
                codePoint = ((first & 0x0f) << 12) | ((second & 0x3f) << 6) | (third & 0x3f);
                length = 3;
            }
        } else if ((first & 0xf8) == 0xf0 && index + 3 < value.size()) {
            const auto second = static_cast<unsigned char>(value[index + 1]);
            const auto third = static_cast<unsigned char>(value[index + 2]);
            const auto fourth = static_cast<unsigned char>(value[index + 3]);
            if ((second & 0xc0) == 0x80 && (third & 0xc0) == 0x80 && (fourth & 0xc0) == 0x80) {
                codePoint = ((first & 0x07) << 18) | ((second & 0x3f) << 12) |
                    ((third & 0x3f) << 6) | (fourth & 0x3f);
                length = 4;
            }
        }
        index += length;
        if (codePoint > 0x10ffff || (codePoint >= 0xd800 && codePoint <= 0xdfff) ||
            (length == 2 && codePoint < 0x80) || (length == 3 && codePoint < 0x800) ||
            (length == 4 && codePoint < 0x10000)) {
            codePoint = 0xfffd;
        }
        if (codePoint <= 0xffff) {
            utf16.push_back(static_cast<jchar>(codePoint));
        } else {
            codePoint -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xd800 + (codePoint >> 10)));
            utf16.push_back(static_cast<jchar>(0xdc00 + (codePoint & 0x3ff)));
        }
    }
    return env->NewString(utf16.data(), static_cast<jsize>(utf16.size()));
}

void callStringCallback(jmethodID method, const std::string& value) {
    if (javaVm == nullptr || callbackTarget == nullptr || method == nullptr) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (javaVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (javaVm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring text = newJavaString(env, value);
    if (text != nullptr) {
        env->CallVoidMethod(callbackTarget, method, text);
        env->DeleteLocalRef(text);
    }
    if (env->ExceptionCheck()) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "Discord callback threw an exception");
        env->ExceptionClear();
    }
    if (attached) javaVm->DetachCurrentThread();
}

void callTokensCallback(const std::string& access, const std::string& refresh, const std::string& scopes) {
    if (javaVm == nullptr || callbackTarget == nullptr || tokensUpdatedCallback == nullptr) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (javaVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (javaVm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring accessValue = newJavaString(env, access);
    jstring refreshValue = newJavaString(env, refresh);
    jstring scopesValue = newJavaString(env, scopes);
    if (accessValue != nullptr && refreshValue != nullptr && scopesValue != nullptr) {
        env->CallVoidMethod(callbackTarget, tokensUpdatedCallback, accessValue, refreshValue, scopesValue);
    }
    if (accessValue != nullptr) env->DeleteLocalRef(accessValue);
    if (refreshValue != nullptr) env->DeleteLocalRef(refreshValue);
    if (scopesValue != nullptr) env->DeleteLocalRef(scopesValue);
    if (env->ExceptionCheck()) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "Discord token callback threw an exception");
        env->ExceptionClear();
    }
    if (attached) javaVm->DetachCurrentThread();
}

void callTwoStringCallback(jmethodID method, const std::string& first, const std::string& second) {
    if (javaVm == nullptr || callbackTarget == nullptr || method == nullptr) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (javaVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (javaVm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring firstValue = newJavaString(env, first);
    jstring secondValue = newJavaString(env, second);
    if (firstValue != nullptr && secondValue != nullptr) {
        env->CallVoidMethod(callbackTarget, method, firstValue, secondValue);
    }
    if (firstValue != nullptr) env->DeleteLocalRef(firstValue);
    if (secondValue != nullptr) env->DeleteLocalRef(secondValue);
    if (env->ExceptionCheck()) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "Discord message callback threw an exception");
        env->ExceptionClear();
    }
    if (attached) javaVm->DetachCurrentThread();
}

const char* statusLabel(discordpp::StatusType status) {
    switch (status) {
        case discordpp::StatusType::Idle: return "Idle";
        case discordpp::StatusType::Dnd: return "Do Not Disturb";
        case discordpp::StatusType::Streaming: return "Streaming";
        case discordpp::StatusType::Online: return "Online";
        case discordpp::StatusType::Offline:
        case discordpp::StatusType::Invisible: return "Offline";
        case discordpp::StatusType::Blocked: return "Blocked";
        default: return "Unknown";
    }
}

std::string userJson(const discordpp::UserHandle& user) {
    auto name = user.DisplayName();
    if (name.empty()) name = user.Username();
    const auto avatar = user.AvatarUrl(
        discordpp::UserHandle::AvatarType::Gif,
        discordpp::UserHandle::AvatarType::Png);
    return "{\"id\":" + toJsonString(std::to_string(user.Id())) +
        ",\"name\":" + toJsonString(name) +
        ",\"username\":" + toJsonString(user.Username()) +
        ",\"avatarUrl\":" + toJsonString(avatar) + "}";
}

std::string messageJson(const discordpp::MessageHandle& message) {
    const auto additional = message.AdditionalContent();
    const bool hasAdditionalContent = additional.has_value() && additional->Count() > 0;
    auto content = message.Content();
    if (content.empty() && hasAdditionalContent) content = "Shared content (open Discord to view).";
    return "{\"id\":" + toJsonString(std::to_string(message.Id())) +
        ",\"authorId\":" + toJsonString(std::to_string(message.AuthorId())) +
        ",\"content\":" + toJsonString(content) +
        ",\"sentAtMillis\":" + std::to_string(message.SentTimestamp()) +
        ",\"additionalContent\":" + (hasAdditionalContent ? "true" : "false") + "}";
}

void sendMessageToKotlin(uint64_t messageId, jmethodID callback) {
    if (!client || callback == nullptr) return;
    const auto message = client->GetMessageHandle(messageId);
    if (!message.has_value()) return;
    const auto recipientId = message->RecipientId();
    if (recipientId == 0) return;
    callTwoStringCallback(callback, std::to_string(recipientId), messageJson(*message));
}

void loadMessages(uint64_t recipientId) {
    if (!client || recipientId == 0) return;
    client->GetUserMessagesWithLimit(recipientId, 50, [recipientId](
        discordpp::ClientResult result,
        std::vector<discordpp::MessageHandle> messages) {
        if (!result.Successful()) {
            const auto reason = result.Status() == discordpp::HttpStatusCode::NotFound
                ? "Recent history is unavailable until both people have used Lumen."
                : "Discord couldn't load recent messages. Try again.";
            __android_log_print(ANDROID_LOG_WARN, kTag, "Discord message history failed (HTTP %d)",
                static_cast<int>(result.Status()));
            callTwoStringCallback(
                messageFailureCallback,
                std::to_string(recipientId),
                reason);
            return;
        }
        std::string json = "[";
        bool first = true;
        for (const auto& message : messages) {
            if (!first) json += ',';
            first = false;
            json += messageJson(message);
        }
        json += ']';
        callTwoStringCallback(messagesLoadedCallback, std::to_string(recipientId), json);
    });
}

void publishFriends() {
    if (!client) return;
    std::vector<uint64_t> seen;
    std::string json = "[";
    bool first = true;
    const discordpp::RelationshipGroupType groups[] = {
        discordpp::RelationshipGroupType::OnlinePlayingGame,
        discordpp::RelationshipGroupType::OnlineElsewhere,
        discordpp::RelationshipGroupType::Offline,
    };
    for (const auto group : groups) {
        const auto relationships = client->GetRelationshipsByGroup(group);
        for (const auto& relationship : relationships) {
            if (relationship.DiscordRelationshipType() != discordpp::RelationshipType::Friend) continue;
            const auto userId = relationship.Id();
            if (std::find(seen.begin(), seen.end(), userId) != seen.end()) continue;
            const auto user = relationship.User();
            if (!user) continue;
            auto name = user->DisplayName();
            if (name.empty()) name = user->Username();
            if (name.empty()) continue;
            seen.push_back(userId);
            const auto activity = user->GameActivity();
            if (!first) json += ',';
            first = false;
            json += "{\"name\":" + toJsonString(name) +
                ",\"id\":" + toJsonString(std::to_string(userId)) +
                ",\"username\":" + toJsonString(user->Username()) +
                ",\"avatarUrl\":" + toJsonString(user->AvatarUrl(
                    discordpp::UserHandle::AvatarType::Gif,
                    discordpp::UserHandle::AvatarType::Png)) +
                ",\"status\":" + toJsonString(statusLabel(user->Status())) +
                ",\"activityName\":" + (activity ? toJsonString(activity->Name()) : "null") +
                ",\"activityDetails\":" + (activity ? optionalJsonString(activity->Details()) : "null") +
                ",\"activityState\":" + (activity ? optionalJsonString(activity->State()) : "null") + "}";
        }
    }
    json += ']';
    callStringCallback(friendsCallback, json);
}

void reportFailure(const std::string& message) {
    __android_log_print(ANDROID_LOG_ERROR, kTag, "%s", message.c_str());
    callStringCallback(failureCallback, message);
}

void connectWithToken(
    std::string newAccessToken,
    std::string newRefreshToken,
    discordpp::AuthorizationTokenType tokenType,
    std::string scopes) {
    if (newRefreshToken.empty() || newAccessToken.empty()) {
        refreshing = false;
        connecting = false;
        reportFailure("Discord returned an incomplete sign-in.");
        return;
    }
    refreshToken = newRefreshToken;
    const bool wasConnected = connected;
    client->UpdateToken(tokenType, newAccessToken, [
        newAccessToken = std::move(newAccessToken),
        newRefreshToken = std::move(newRefreshToken),
        scopes = std::move(scopes),
        wasConnected](discordpp::ClientResult result) {
        if (!result.Successful()) {
            refreshing = false;
            connecting = false;
            const auto error = result.Error();
            reportFailure(error.empty() ? "Discord couldn't update the sign-in." : error);
            return;
        }
        accessToken = newAccessToken;
        refreshing = false;
        callTokensCallback(newAccessToken, newRefreshToken, scopes);
        if (!wasConnected) {
            connecting = true;
            client->Connect();
        }
    });
}

void refreshSavedToken() {
    if (!client || refreshToken.empty() || refreshing) return;
    refreshing = true;
    client->RefreshToken(applicationId, refreshToken, [](
        discordpp::ClientResult result,
        std::string newAccessToken,
        std::string newRefreshToken,
        discordpp::AuthorizationTokenType tokenType,
        int32_t,
        std::string scopes) {
        if (!result.Successful()) {
            refreshing = false;
            connecting = false;
            const auto error = result.Error();
            reportFailure(error.empty() ? "Discord sign-in expired. Sign in again." : error);
            return;
        }
        connectWithToken(std::move(newAccessToken), std::move(newRefreshToken), tokenType, std::move(scopes));
    });
}

void authorize(bool requestCommunicationScopes) {
    if (!client) {
        reportFailure("Discord couldn't start. Try again.");
        return;
    }
    connecting = false;
    startupRefreshAttempted = false;
    auto verifier = client->CreateAuthorizationCodeVerifier();
    discordpp::AuthorizationArgs args;
    args.SetClientId(applicationId);
    args.SetScopes(requestCommunicationScopes
        ? discordpp::Client::GetDefaultCommunicationScopes()
        : discordpp::Client::GetDefaultPresenceScopes());
    args.SetCodeChallenge(verifier.Challenge());
    client->Authorize(std::move(args), [verifier = std::move(verifier)](
        discordpp::ClientResult result,
        std::string code,
        std::string redirectUri) {
        if (!result.Successful()) {
            const auto error = result.Error();
            reportFailure(error.empty() ? "Discord sign-in was cancelled." : error);
            return;
        }
        client->GetToken(applicationId, code, verifier.Verifier(), redirectUri, [](
            discordpp::ClientResult tokenResult,
            std::string newAccessToken,
            std::string newRefreshToken,
            discordpp::AuthorizationTokenType tokenType,
            int32_t,
            std::string scopes) {
            if (!tokenResult.Successful()) {
                const auto error = tokenResult.Error();
                reportFailure(error.empty() ? "Discord couldn't finish sign-in." : error);
                return;
            }
            connectWithToken(
                std::move(newAccessToken),
                std::move(newRefreshToken),
                tokenType,
                std::move(scopes));
        });
    });
}

}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    javaVm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeStart(
    JNIEnv* env,
    jobject self,
    jstring applicationIdValue) {
    const std::string applicationIdText = fromJava(env, applicationIdValue);
    char* end = nullptr;
    const auto parsedApplicationId = std::strtoull(applicationIdText.c_str(), &end, 10);
    if (parsedApplicationId == 0 || end == applicationIdText.c_str() || *end != '\0') {
        reportFailure("Invalid Discord application ID.");
        return JNI_FALSE;
    }

    jclass type = env->GetObjectClass(self);
    if (type == nullptr) return JNI_FALSE;
    const auto tokenMethod = env->GetMethodID(type, "onNativeTokensUpdated", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    const auto readyMethod = env->GetMethodID(type, "onNativeReady", "(Ljava/lang/String;)V");
    const auto friendsMethod = env->GetMethodID(type, "onNativeFriendsUpdated", "(Ljava/lang/String;)V");
    const auto messageSummariesMethod = env->GetMethodID(type, "onNativeMessageSummaries", "(Ljava/lang/String;)V");
    const auto messagesLoadedMethod = env->GetMethodID(type, "onNativeMessagesLoaded", "(Ljava/lang/String;Ljava/lang/String;)V");
    const auto messageReceivedMethod = env->GetMethodID(type, "onNativeMessageReceived", "(Ljava/lang/String;Ljava/lang/String;)V");
    const auto messageSentMethod = env->GetMethodID(type, "onNativeMessageSent", "(Ljava/lang/String;Ljava/lang/String;)V");
    const auto messageFailureMethod = env->GetMethodID(type, "onNativeMessageFailure", "(Ljava/lang/String;Ljava/lang/String;)V");
    const auto failureMethod = env->GetMethodID(type, "onNativeFailure", "(Ljava/lang/String;)V");
    env->DeleteLocalRef(type);
    if (tokenMethod == nullptr || readyMethod == nullptr || friendsMethod == nullptr || messageSummariesMethod == nullptr ||
        messagesLoadedMethod == nullptr || messageReceivedMethod == nullptr ||
        messageSentMethod == nullptr || messageFailureMethod == nullptr || failureMethod == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "Couldn't bind Discord callbacks");
        return JNI_FALSE;
    }

    if (callbackTarget != nullptr) env->DeleteGlobalRef(callbackTarget);
    callbackTarget = env->NewGlobalRef(self);
    tokensUpdatedCallback = tokenMethod;
    readyCallback = readyMethod;
    friendsCallback = friendsMethod;
    messageSummariesCallback = messageSummariesMethod;
    messagesLoadedCallback = messagesLoadedMethod;
    messageReceivedCallback = messageReceivedMethod;
    messageSentCallback = messageSentMethod;
    messageFailureCallback = messageFailureMethod;
    failureCallback = failureMethod;
    applicationId = parsedApplicationId;

    if (!client) client = std::make_unique<discordpp::Client>();
    client->SetApplicationId(applicationId);
    client->SetStatusChangedCallback([](
        discordpp::Client::Status status,
        discordpp::Client::Error error,
        int32_t) {
        if (status == discordpp::Client::Status::Ready) {
            connected = true;
            connecting = false;
            const auto user = client->GetCurrentUserV2();
            callStringCallback(readyCallback, user ? userJson(*user) : "{\"id\":\"\",\"name\":\"Discord\",\"username\":\"Discord\",\"avatarUrl\":null}");
            publishFriends();
        } else if (status == discordpp::Client::Status::Disconnected &&
                   error != discordpp::Client::Error::None) {
            connected = false;
            if (connecting && !refreshing && !startupRefreshAttempted && !refreshToken.empty()) {
                startupRefreshAttempted = true;
                refreshSavedToken();
            } else {
                reportFailure(kConnectionError);
            }
        }
    });
    client->SetRelationshipGroupsUpdatedCallback([](uint64_t) {
        publishFriends();
    });
    client->SetUserUpdatedCallback([](uint64_t) {
        publishFriends();
    });
    client->SetMessageCreatedCallback([](uint64_t messageId) {
        sendMessageToKotlin(messageId, messageReceivedCallback);
    });
    client->SetTokenExpirationCallback([] {
        if (!refreshing && !refreshToken.empty()) refreshSavedToken();
    });
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeRunCallbacks(
    JNIEnv*,
    jobject) {
    discordpp::RunCallbacks();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeConnect(
    JNIEnv* env,
    jobject,
    jstring accessTokenValue,
    jstring refreshTokenValue) {
    if (!client) {
        reportFailure("Discord couldn't start. Try again.");
        return;
    }
    ++sessionGeneration;
    accessToken = fromJava(env, accessTokenValue);
    refreshToken = fromJava(env, refreshTokenValue);
    connected = false;
    connecting = true;
    refreshing = false;
    startupRefreshAttempted = false;
    if (accessToken.empty() || refreshToken.empty()) {
        reportFailure("Discord sign-in couldn't be restored. Sign in again.");
        return;
    }
    const auto savedAccessToken = accessToken;
    client->UpdateToken(discordpp::AuthorizationTokenType::Bearer, savedAccessToken,
        [savedAccessToken](discordpp::ClientResult result) {
            if (!result.Successful()) {
                connecting = false;
                startupRefreshAttempted = true;
                refreshSavedToken();
                return;
            }
            accessToken = savedAccessToken;
            connecting = true;
            client->Connect();
        });
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeLoadMessageSummaries(
    JNIEnv*, jobject) {
    if (!client || !connected) return;
    const auto generation = sessionGeneration;
    client->GetUserMessageSummaries([generation](
        discordpp::ClientResult result,
        std::vector<discordpp::UserMessageSummary> summaries) {
        if (!connected || generation != sessionGeneration) return;
        if (!result.Successful()) {
            __android_log_print(ANDROID_LOG_WARN, kTag, "Discord conversation summaries failed (HTTP %d)",
                static_cast<int>(result.Status()));
            return;
        }
        std::string json = "[";
        bool first = true;
        for (const auto& summary : summaries) {
            if (summary.UserId() == 0 || summary.LastMessageId() == 0) continue;
            if (!first) json += ',';
            first = false;
            json += "{\"userId\":" + toJsonString(std::to_string(summary.UserId())) +
                ",\"lastMessageId\":" + toJsonString(std::to_string(summary.LastMessageId())) + "}";
        }
        json += ']';
        callStringCallback(messageSummariesCallback, json);
    });
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeAuthorize(
    JNIEnv*,
    jobject) {
    authorize(false);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeAuthorizeForMessages(
    JNIEnv*,
    jobject) {
    authorize(true);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeOpenConversation(
    JNIEnv* env,
    jobject,
    jstring recipientIdValue) {
    const auto recipientText = fromJava(env, recipientIdValue);
    char* end = nullptr;
    const auto recipientId = std::strtoull(recipientText.c_str(), &end, 10);
    if (recipientId == 0 || end == recipientText.c_str() || *end != '\0') {
        callTwoStringCallback(messageFailureCallback, recipientText, "This Discord friend couldn't be opened.");
        return;
    }
    loadMessages(recipientId);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeSendMessage(
    JNIEnv* env,
    jobject,
    jstring recipientIdValue,
    jstring contentValue) {
    const auto recipientText = fromJava(env, recipientIdValue);
    const auto content = fromJava(env, contentValue);
    char* end = nullptr;
    const auto recipientId = std::strtoull(recipientText.c_str(), &end, 10);
    if (!client || recipientId == 0 || end == recipientText.c_str() || *end != '\0' || content.empty()) {
        callTwoStringCallback(messageFailureCallback, recipientText, "This Discord message couldn't be sent.");
        return;
    }
    client->SendUserMessage(recipientId, content, [recipientId, content](
        discordpp::ClientResult result,
        uint64_t messageId) {
        if (!result.Successful()) {
            callTwoStringCallback(
                messageFailureCallback,
                std::to_string(recipientId),
                "Discord couldn't send this message.");
            return;
        }
        const auto message = client->GetMessageHandle(messageId);
        if (message.has_value()) {
            callTwoStringCallback(
                messageSentCallback,
                std::to_string(recipientId),
                messageJson(*message));
            return;
        }
        const auto user = client->GetCurrentUserV2();
        const auto authorId = user ? user->Id() : 0;
        const auto sentAtMillis = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::system_clock::now().time_since_epoch()).count();
        const auto json = "{\"id\":" + toJsonString(std::to_string(messageId)) +
            ",\"authorId\":" + toJsonString(std::to_string(authorId)) +
            ",\"content\":" + toJsonString(content) +
            ",\"sentAtMillis\":" + std::to_string(sentAtMillis) +
            ",\"additionalContent\":false}";
        callTwoStringCallback(messageSentCallback, std::to_string(recipientId), json);
    });
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeSetChatVisible(
    JNIEnv*,
    jobject,
    jboolean visible) {
    if (client) client->SetShowingChat(visible == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeRefresh(
    JNIEnv* env,
    jobject,
    jstring refreshTokenValue) {
    if (!client) {
        reportFailure("Discord couldn't start. Try again.");
        return;
    }
    refreshToken = fromJava(env, refreshTokenValue);
    connected = false;
    connecting = false;
    startupRefreshAttempted = true;
    refreshSavedToken();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeUpdate(
    JNIEnv* env,
    jobject,
    jstring titleValue,
    jstring artworkUrlValue) {
    if (!client) return;
    const std::string title = fromJava(env, titleValue);
    if (title.empty()) return;
    const std::string artworkUrl = fromJava(env, artworkUrlValue);

    discordpp::Activity activity;
    activity.SetName(title);
    activity.SetType(discordpp::ActivityTypes::Playing);
    activity.SetDetails("Playing on Odin 3 Portal");
    if (!artworkUrl.empty()) {
        discordpp::ActivityAssets assets;
        assets.SetLargeImage(artworkUrl);
        activity.SetAssets(std::move(assets));
    }
    client->UpdateRichPresence(std::move(activity), [](discordpp::ClientResult result) {
        const auto error = result.Error();
        if (!error.empty()) {
            __android_log_print(ANDROID_LOG_ERROR, kTag, "Rich Presence update failed: %s", error.c_str());
        }
    });
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeClear(
    JNIEnv*,
    jobject) {
    if (client) client->ClearRichPresence();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeDisconnect(
    JNIEnv*,
    jobject) {
    ++sessionGeneration;
    if (!client) return;
    client->ClearRichPresence();
    client->Disconnect();
    accessToken.clear();
    connected = false;
    connecting = false;
    refreshing = false;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_odinportal_lumen_home_launch_AndroidDiscordPresencePlatform_nativeSignOut(
    JNIEnv*,
    jobject) {
    ++sessionGeneration;
    if (!client) {
        accessToken.clear();
        refreshToken.clear();
        return;
    }
    client->ClearRichPresence();
    if (accessToken.empty()) {
        client->Disconnect();
        refreshToken.clear();
        connected = false;
        connecting = false;
        return;
    }
    client->RevokeToken(applicationId, accessToken, [](discordpp::ClientResult result) {
        if (!result.Successful()) {
            const auto error = result.Error();
            __android_log_print(ANDROID_LOG_WARN, kTag, "Discord token revocation failed: %s", error.c_str());
        }
        accessToken.clear();
        refreshToken.clear();
        connected = false;
        connecting = false;
        client->Disconnect();
    });
    refreshToken.clear();
    refreshing = false;
}
