package com.learnrun.friends.api;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.friends.relation.FriendBlockService;
import com.learnrun.friends.relation.FriendViews.BlockedPeer;
import com.learnrun.shared.json.Required;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 차단·해제·차단 목록(T031, contracts/openapi.yaml {@code /me/blocks}). 차단 목록은 차단한 사람만 본다. */
@RestController
@RequestMapping("/api/v1/me/blocks")
@RequiredArgsConstructor
public class BlocksController {
  private final FriendBlockService blocks;

  @GetMapping
  public BlockList list(@AuthenticationPrincipal AuthenticatedUser user) {
    return new BlockList(blocks.list(user.userId()));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void block(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody BlockCreate body) {
    blocks.block(user.userId(), body.peerId());
  }

  @DeleteMapping("/{peerId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void unblock(
      @AuthenticationPrincipal AuthenticatedUser user, @PathVariable("peerId") UUID peerId) {
    blocks.unblock(user.userId(), peerId);
  }

  public record BlockCreate(@Required UUID peerId) {}

  public record BlockList(List<BlockedPeer> blocks) {}
}
