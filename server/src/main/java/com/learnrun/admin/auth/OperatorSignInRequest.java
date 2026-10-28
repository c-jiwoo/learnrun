package com.learnrun.admin.auth;

import com.learnrun.shared.json.Required;

/**
 * contracts/openapi.yaml operatorSignIn 요청. login은 tailscale serve가 붙인 Tailscale-User-Login 값이다.
 */
public record OperatorSignInRequest(@Required String login) {}
