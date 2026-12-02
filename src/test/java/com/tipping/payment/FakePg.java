package com.tipping.payment;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

// 테스트용 가짜 결제대행사. 별도 앱(tipping-fake-pg)에 의존하지 않고 요청 경로별로 응답을 미리 정해 둔다.
// 정해 둔 응답이 없으면 기본 응답: 확정·해제는 성공, 조회는 "받은 적 없음(NONE)", 헬스는 200.
class FakePg {

    private final MockWebServer server = new MockWebServer();
    private final Map<String, Deque<MockResponse>> programmed = new ConcurrentHashMap<>();
    private final List<RecordedRequest> received = new CopyOnWriteArrayList<>();

    FakePg() {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                received.add(request);
                String path = request.getPath();
                Deque<MockResponse> queue = programmed.get(path);
                MockResponse next = queue == null ? null : pollSafely(queue);
                return next != null ? next : defaultResponse(path);
            }
        });
        try {
            server.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static synchronized MockResponse pollSafely(Deque<MockResponse> queue) {
        return queue.poll();
    }

    String url() {
        return server.url("/").toString().replaceAll("/$", "");
    }

    void reset() {
        programmed.clear();
        received.clear();
    }

    // 다음 요청부터 이 경로는 이 응답들을 차례로 돌려준다. 다 쓰면 기본 응답으로 돌아간다.
    void program(String path, MockResponse... responses) {
        Deque<MockResponse> queue = programmed.computeIfAbsent(path, k -> new ArrayDeque<>());
        synchronized (queue) {
            for (MockResponse r : responses) {
                queue.add(r);
            }
        }
    }

    List<RecordedRequest> requestsTo(String path) {
        return received.stream().filter(r -> path.equals(r.getPath())).toList();
    }

    static MockResponse json(int status, String body) {
        return new MockResponse().setResponseCode(status).addHeader("Content-Type", "application/json").setBody(body);
    }

    // 연결을 바로 끊는다: 티핑은 "응답 없음 = 결과 모름"으로 본다
    static MockResponse disconnect() {
        return new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START);
    }

    private static MockResponse defaultResponse(String path) {
        return switch (path) {
            case "/pg/captures" -> json(200, "{\"result\":\"SUCCESS\",\"status\":\"CAPTURED\",\"pgTxId\":\"PGTX-CAP\"}");
            case "/pg/releases" -> json(200, "{\"result\":\"SUCCESS\",\"status\":\"RELEASED\"}");
            case "/pg/inquire" -> json(200, "{\"result\":\"UNKNOWN\",\"status\":\"NONE\"}");
            case "/pg/health" -> json(200, "{\"status\":\"UP\"}");
            default -> json(404, "{}");
        };
    }
}
