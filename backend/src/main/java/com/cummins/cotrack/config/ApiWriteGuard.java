package com.cummins.cotrack.config;

import com.cummins.cotrack.web.Access;
import com.cummins.cotrack.web.ApiException;
import jakarta.servlet.http.*;
import java.util.Set;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.util.ServletRequestPathUtils;

/** Requires a live account for every API route other than sign-in and CSRF bootstrap. */
@Configuration
public class ApiWriteGuard implements WebMvcConfigurer {
    private final Access access;
    public ApiWriteGuard(Access access){this.access=access;}
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) {
                String method=req.getMethod();
                if(method.equals("OPTIONS"))return true;
                if(!Set.of("GET","HEAD").contains(method)&&!"1".equals(req.getHeader("X-CO-Track-Request")))
                    throw ApiException.forbidden("Request could not be verified");
                String path=ServletRequestPathUtils.getParsedRequestPath(req).pathWithinApplication().value();
                if(!(method.equals("GET")&&path.equals("/api/account/csrf"))&&!(method.equals("POST")&&path.equals("/api/account/login")))
                    access.requireAuthenticated();
                return true;
            }
        }).addPathPatterns("/api/**");
    }
}
