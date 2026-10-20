package com.learnrun.auth;

import org.springframework.http.HttpStatus;

public record AuthFailure(HttpStatus status, String code) {}
