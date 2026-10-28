package com.learnrun.friends.push;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/**
 * Firebase Admin SDK HTTP v1로 보내는 {@link FcmTransport}(T073). service account는 JSON 파일 경로나 JSON을
 * base64로 인코딩한 값으로 받는다(환경 변수 {@code LEARNRUN_FRIENDS_FCM_CREDENTIALS}). 값을 로그에 남기지 않는다.
 */
public class FirebaseFcmTransport implements FcmTransport {
  private static final String APP_NAME = "learnrun-friends";

  private final FirebaseMessaging messaging;

  FirebaseFcmTransport(FirebaseMessaging messaging) {
    this.messaging = messaging;
  }

  public static FirebaseFcmTransport create(String credentials) {
    try (InputStream json = open(credentials)) {
      FirebaseOptions options =
          FirebaseOptions.builder().setCredentials(GoogleCredentials.fromStream(json)).build();
      FirebaseApp app =
          FirebaseApp.getApps().stream()
              .filter(it -> it.getName().equals(APP_NAME))
              .findFirst()
              .orElseGet(() -> FirebaseApp.initializeApp(options, APP_NAME));
      return new FirebaseFcmTransport(FirebaseMessaging.getInstance(app));
    } catch (IOException e) {
      throw new UncheckedIOException("Firebase service account를 읽지 못했다", e);
    }
  }

  private static InputStream open(String credentials) throws IOException {
    String value = credentials.trim();
    if (value.startsWith("{") || Files.isRegularFile(Path.of(value))) {
      return value.startsWith("{")
          ? new ByteArrayInputStream(value.getBytes())
          : Files.newInputStream(Path.of(value));
    }
    return new ByteArrayInputStream(Base64.getDecoder().decode(value));
  }

  @Override
  public void send(FcmRequest request) throws FcmSendException {
    Message message =
        Message.builder()
            .setToken(request.token())
            .putAllData(request.data())
            .setAndroidConfig(
                AndroidConfig.builder()
                    .setPriority(
                        "high".equals(request.priority())
                            ? AndroidConfig.Priority.HIGH
                            : AndroidConfig.Priority.NORMAL)
                    .setTtl(request.ttl().toMillis())
                    .setCollapseKey(request.collapseKey())
                    .build())
            .build();
    try {
      messaging.send(message);
    } catch (FirebaseMessagingException e) {
      throw new FcmSendException(map(e.getMessagingErrorCode()), e);
    }
  }

  static FcmError map(MessagingErrorCode code) {
    if (code == null) {
      return FcmError.OTHER;
    }
    return switch (code) {
      case UNREGISTERED -> FcmError.UNREGISTERED;
      case INVALID_ARGUMENT -> FcmError.INVALID_ARGUMENT;
      case UNAVAILABLE -> FcmError.UNAVAILABLE;
      case INTERNAL -> FcmError.INTERNAL;
      case QUOTA_EXCEEDED -> FcmError.QUOTA_EXCEEDED;
      case SENDER_ID_MISMATCH -> FcmError.SENDER_ID_MISMATCH;
      default -> FcmError.OTHER;
    };
  }
}
