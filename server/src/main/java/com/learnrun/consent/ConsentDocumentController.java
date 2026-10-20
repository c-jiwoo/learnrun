package com.learnrun.consent;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ConsentDocumentController {
  private final ConsentDocumentService service;

  @GetMapping("/consent-documents")
  public List<ConsentDocument> currentDocuments() {
    return service.current();
  }
}
