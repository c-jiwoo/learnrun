package com.learnrun.run;

import java.util.List;

public record RunPage(List<RunView> items, String nextCursor, boolean hasMore) {
  public RunPage {
    items = List.copyOf(items);
  }
}
