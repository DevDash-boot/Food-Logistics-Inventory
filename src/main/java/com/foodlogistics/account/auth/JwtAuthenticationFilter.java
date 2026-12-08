package com.foodlogistics.account.auth;

import com.auth0.jwt.exceptions.JWTVerificationException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/*
1. 검증 성공시 : 헤더 조회 -> 헤더 검증 + doFilter ->  jwtVerify로 검증과 인증정보 생성 -> 인증정보를 인증객체에 생성과 저장 -> 다음필터로.

2. 검증 실패시 : catch에서 바로 예외를 잡아버리면 다음 순서인 ExceptionTranslationFilter에 도달하지 못하여 이 에러가 항상 401로 잡힌다.
그럼 실패이유가 토큰만료인지 토큰정보가 유효하지 않은지 등 사용자에게 정확한 이유 전달이 불가능하여 catch에서 예외를 바로 잡지 않고
실패객체를 저장하여 다음 필터에서 이 실패객체를 보고 어떤 예외를 던져줄지 정함.
 */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtUtil jwtUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest req , HttpServletResponse res, FilterChain filterChain) throws ServletException, IOException {
        String header = req.getHeader(JwtUtil.HEADER);

        /*
         헤더 타입이 안맞으면 바로 다음 필터로 넘김.(헤더 검증) doFilter없이 return해버리면 로그인요청까지 도달하지 못해 로그인조차 못함.
         로그인 요청헤더는 토큰이 없으므로.
         */
        if(header == null || !header.startsWith(JwtUtil.TOKEN_PREFIX)) {
            filterChain.doFilter(req , res);
            return;
        }


        try {
            String jwt = header.substring(JwtUtil.TOKEN_PREFIX.length());
            JwtPrincipal jwtPrincipal = jwtUtil.jwtVerify(jwt);

            // (principal(인증정보) , credential(본인임을 증명하는 값 - 패스워드) , authorities(이 유저가 갖고있는 권한들))
            // 여기 도달했다는건 로그인된 상태이며 이미 DAO인증으로 패스워드 인증됐으므로 credential - null.
            UsernamePasswordAuthenticationToken token =
                    new UsernamePasswordAuthenticationToken(jwtPrincipal , null , jwtPrincipal.authorities());

            // setContext(token)을 하면 타입이 안맞음. --> getContext로 현재 정보를 꺼내서 거기에 token을 그대로 저장.
            SecurityContextHolder.getContext().setAuthentication(token);

        }catch (JWTVerificationException e) {
            SecurityContextHolder.clearContext();
            req.setAttribute(JWTVerificationException.class.getName() , e);
        }
        filterChain.doFilter(req , res);
    }
}
