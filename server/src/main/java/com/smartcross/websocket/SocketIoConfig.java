package com.smartcross.websocket;

import io.socket.engineio.server.EngineIoServer;
import io.socket.engineio.server.EngineIoServerOptions;
import io.socket.socketio.server.SocketIoServer;
import io.socket.socketio.server.SocketIoServerOptions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.io.IOException;

@Configuration
@EnableWebSocket
public class SocketIoConfig implements WebSocketConfigurer {
    private final EngineIoWebSocketHandler webSocketHandler;

    public SocketIoConfig(EngineIoWebSocketHandler webSocketHandler) {
        this.webSocketHandler = webSocketHandler;
    }

    @Bean
    public static EngineIoServer engineIoServer() {
        EngineIoServerOptions options = EngineIoServerOptions.newFromDefault();
        options.setPingInterval(20000);
        options.setPingTimeout(20000);
        options.setAllowedCorsOrigins(EngineIoServerOptions.ALLOWED_CORS_ORIGIN_ALL);
        return new EngineIoServer(options);
    }

    @Bean
    public static SocketIoServer socketIoServer(EngineIoServer engineIoServer) {
        SocketIoServerOptions options = SocketIoServerOptions.newFromDefault();
        return new SocketIoServer(engineIoServer, options);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(webSocketHandler, "/socket.io/")
                .setAllowedOriginPatterns("*");
    }

    @Controller
    public static class EngineIoController {
        private final EngineIoServer engineIoServer;

        public EngineIoController(EngineIoServer engineIoServer) {
            this.engineIoServer = engineIoServer;
        }

        @RequestMapping("/socket.io/**")
        public void handle(HttpServletRequest request, HttpServletResponse response) throws IOException {
            engineIoServer.handleRequest(request, response);
        }
    }
}
