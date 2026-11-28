package com.certiverify.application.config;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class InstanceInfoResponseFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(InstanceInfoResponseFilter.class);

    @Value("${server.port:8082}")
    private String serverPort;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        int localPort = request.getLocalPort();
        String activePort = (localPort > 0) ? String.valueOf(localPort) : serverPort;

        if (response instanceof HttpServletResponse httpServletResponse) {
            httpServletResponse.setHeader("X-Served-By-Port", activePort);
            httpServletResponse.setHeader("X-Instance-Id", "application-service:" + activePort);
        }
        log.info("[APPLICATION-SERVICE] Request processed by instance on port: {}", activePort);
        chain.doFilter(request, response);
    }
}

