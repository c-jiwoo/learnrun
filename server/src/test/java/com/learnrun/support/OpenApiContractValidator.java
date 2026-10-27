package com.learnrun.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.networknt.schema.JsonMetaSchema;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.NonValidationKeyword;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;

/**
 * {@code specs/001-foundation/contracts/openapi.yaml}(OpenAPI 3.1)로 요청·응답 본문을 검사한다. 3.1 schema는
 * JSON Schema 2020-12라 networknt validator로 그대로 검사한다(type: [x, 'null'], const 포함). 경로는 servers[0]의
 * base path(/api/v1)를 뺀 뒤 paths 템플릿과 맞춘다.
 */
public class OpenApiContractValidator {
  private static final String JSON = "application/json";
  private static final Set<String> HTTP_METHODS =
      Set.of("get", "put", "post", "delete", "patch", "head", "options");

  private final ObjectMapper mapper = new ObjectMapper();
  private final JsonNode root;
  private final Path specDir;
  private final String basePath;
  // 다른 계약 파일을 가리키는 $ref(예: 009 → ../../001-foundation/contracts/openapi.yaml#/...)용. 파일마다 한 번만 읽는다.
  private final Map<Path, JsonNode> documents = new ConcurrentHashMap<>();

  // components는 참조 해석용으로 넣은 키라 검증 keyword가 아니다.
  private final JsonSchemaFactory factory =
      JsonSchemaFactory.getInstance(
          SpecVersion.VersionFlag.V202012,
          builder ->
              builder.metaSchema(
                  JsonMetaSchema.builder(JsonMetaSchema.getV202012())
                      .keyword(new NonValidationKeyword("components"))
                      .build()));
  private final SchemaValidatorsConfig config =
      SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
  private final Map<String, JsonSchema> schemas = new ConcurrentHashMap<>();
  private final List<Operation> operations = new ArrayList<>();
  private final String version;

  public OpenApiContractValidator() {
    this(defaultSpecPath());
  }

  @SneakyThrows
  public OpenApiContractValidator(Path specPath) {
    root = readYaml(specPath);
    specDir = specPath.toAbsolutePath().normalize().getParent();
    String path = new URI(root.path("servers").path(0).path("url").asText("/")).getPath();
    basePath = trimEnd(path, '/');
    root.path("paths")
        .properties()
        .forEach(
            template ->
                template
                    .getValue()
                    .properties()
                    .forEach(
                        method -> {
                          if (HTTP_METHODS.contains(method.getKey())) {
                            operations.add(
                                new Operation(
                                    method.getKey().toUpperCase(),
                                    template.getKey(),
                                    templateRegex(template.getKey()),
                                    method.getValue()));
                          }
                        }));
    version = root.path("info").path("version").asText();
  }

  public static OpenApiContractValidator shared() {
    return Shared.INSTANCE;
  }

  // 처음 쓸 때 한 번만 읽는다.
  private static final class Shared {
    static final OpenApiContractValidator INSTANCE = new OpenApiContractValidator();
  }

  public static Path defaultSpecPath() {
    String path = System.getProperty("learnrun.openapi.path");
    return path != null
        ? Path.of(path)
        : Path.of("..", "specs", "001-foundation", "contracts", "openapi.yaml");
  }

  /**
   * 001 계약 옆의 다른 spec 계약({@code specs/<spec>/contracts/openapi.yaml})을 읽는다. 공통 오류 등은 그 계약이 상대 경로
   * $ref로 001을 가리킨다.
   */
  public static OpenApiContractValidator forSpec(String spec) {
    Path specs = defaultSpecPath().toAbsolutePath().normalize().getParent().getParent().getParent();
    return new OpenApiContractValidator(specs.resolve(spec).resolve("contracts/openapi.yaml"));
  }

  public String getVersion() {
    return version;
  }

  public List<String> validateRequest(String method, String uri, @Nullable String body) {
    Operation op = find(method, uri);
    if (op == null) {
      return List.of(method + " " + uri + " is not in the contract");
    }
    Resolved resolvedBody = resolve(op.node().path("requestBody"));
    JsonNode requestBody = resolvedBody.node();
    if (requestBody.isMissingNode()) {
      return isNullOrBlank(body) ? List.of() : List.of(op.id() + ": request body is not allowed");
    }
    if (isNullOrBlank(body)) {
      return requestBody.path("required").asBoolean(false)
          ? List.of(op.id() + ": request body is required")
          : List.of();
    }
    JsonNode schema = requestBody.path("content").path(JSON).path("schema");
    return validate(op.id() + " request", schema, resolvedBody.document(), body);
  }

  public List<String> validateResponse(
      String method, String uri, int status, @Nullable String body) {
    Operation op = find(method, uri);
    if (op == null) {
      return List.of(method + " " + uri + " is not in the contract");
    }
    JsonNode responses = op.node().path("responses");
    JsonNode byStatus = responses.path(Integer.toString(status));
    Resolved resolved = resolve(byStatus.isMissingNode() ? responses.path("default") : byStatus);
    JsonNode response = resolved.node();
    if (response.isMissingNode()) {
      return List.of(op.id() + ": status " + status + " is not documented");
    }
    JsonNode schema = response.path("content").path(JSON).path("schema");
    if (schema.isMissingNode()) {
      return isNullOrBlank(body)
          ? List.of()
          : List.of(op.id() + " " + status + ": response body is not allowed");
    }
    if (isNullOrBlank(body)) {
      return List.of(op.id() + " " + status + ": response body is required");
    }
    return validate(op.id() + " " + status + " response", schema, resolved.document(), body);
  }

  /** components/schemas의 이름 하나로 검사한다. */
  public List<String> validateSchema(String name, String json) {
    return validate(
        name, mapper.createObjectNode().put("$ref", "#/components/schemas/" + name), root, json);
  }

  /** MockMvc 결과의 요청·응답을 모두 검사하고 위반이 있으면 실패시킨다. */
  @SneakyThrows
  public void assertValid(MvcResult result) {
    HttpServletRequest request = result.getRequest();
    String uri = request.getRequestURI();
    List<String> violations =
        new ArrayList<>(
            validateRequest(request.getMethod(), uri, result.getRequest().getContentAsString()));
    violations.addAll(
        validateResponse(
            request.getMethod(),
            uri,
            result.getResponse().getStatus(),
            result.getResponse().getContentAsString()));
    check(violations);
  }

  /** 응답만 검사한다. 일부러 계약을 어긴 요청의 오류 응답 형식을 볼 때 쓴다. */
  @SneakyThrows
  public void assertValidResponse(MvcResult result) {
    HttpServletRequest request = result.getRequest();
    check(
        validateResponse(
            request.getMethod(),
            request.getRequestURI(),
            result.getResponse().getStatus(),
            result.getResponse().getContentAsString()));
  }

  @Nullable
  public String operationId(String method, String uri) {
    Operation op = find(method, uri);
    return op == null ? null : op.id();
  }

  private void check(List<String> violations) {
    if (!violations.isEmpty()) {
      throw new IllegalStateException(
          "OpenAPI " + version + " contract violations:\n" + String.join("\n", violations));
    }
  }

  private List<String> validate(String label, JsonNode schemaNode, JsonNode document, String json) {
    JsonNode instance;
    try {
      instance = mapper.readTree(json);
    } catch (Exception e) {
      return List.of(label + ": body is not JSON");
    }
    return schema(schemaNode, document).validate(instance).stream()
        .map(it -> label + ": " + it.getMessage())
        .sorted()
        .toList();
  }

  // 하위 schema의 #/components/... 참조가 풀리도록 그 schema가 있던 문서의 components를 함께 넣는다.
  private JsonSchema schema(JsonNode node, JsonNode source) {
    return schemas.computeIfAbsent(
        System.identityHashCode(source) + ":" + node,
        key -> {
          ObjectNode document = (ObjectNode) inlineForeignRefs(node, source, source);
          document.set("components", inlineForeignRefs(source.path("components"), source, source));
          return factory.getSchema(document, config);
        });
  }

  // schema 안에서 다른 계약 파일을 가리키는 $ref(예: 005 issuedAt → 001 Instant)는 schema 검사기가 풀지 못하므로 가리키는 schema로
  // 바꿔 넣는다. 그렇게 가져온 schema 안의 #/... 참조는 source의 components에 없으므로 원래 문서에서 찾아 같이 넣는다.
  private JsonNode inlineForeignRefs(JsonNode node, JsonNode document, JsonNode source) {
    if (node.isArray()) {
      ArrayNode copy = mapper.createArrayNode();
      node.forEach(it -> copy.add(inlineForeignRefs(it, document, source)));
      return copy;
    }
    if (!node.isObject()) {
      return node;
    }
    JsonNode ref = node.path("$ref");
    if (ref.isTextual() && (!ref.asText().startsWith("#") || document != source)) {
      Resolved resolved = resolve(node, document);
      return inlineForeignRefs(resolved.node(), resolved.document(), source);
    }
    ObjectNode copy = mapper.createObjectNode();
    node.properties()
        .forEach(e -> copy.set(e.getKey(), inlineForeignRefs(e.getValue(), document, source)));
    return copy;
  }

  private record Resolved(JsonNode node, JsonNode document) {}

  private Resolved resolve(JsonNode node) {
    return resolve(node, root);
  }

  // #/... 는 document 안에서, file.yaml#/... 는 이 계약 파일 기준 상대 경로의 다른 계약에서 찾는다.
  private Resolved resolve(JsonNode node, JsonNode document) {
    JsonNode ref = node.path("$ref");
    if (!ref.isTextual()) {
      return new Resolved(node, document);
    }
    String value = ref.asText();
    int hash = value.indexOf('#');
    String file = hash < 0 ? value : value.substring(0, hash);
    String pointer = hash < 0 ? "" : value.substring(hash + 1);
    JsonNode target =
        file.isEmpty()
            ? document
            : documents.computeIfAbsent(specDir.resolve(file).normalize(), this::readYaml);
    return new Resolved(target.at(pointer), target);
  }

  @SneakyThrows
  private JsonNode readYaml(Path path) {
    return new ObjectMapper(new YAMLFactory()).readTree(Files.readString(path));
  }

  @Nullable
  private Operation find(String method, String uri) {
    if (!uri.startsWith(basePath)) {
      return null;
    }
    String path = uri.substring(basePath.length());
    return operations.stream()
        .filter(
            it -> it.method().equals(method.toUpperCase()) && it.regex().matcher(path).matches())
        .findFirst()
        .orElse(null);
  }

  private record Operation(String method, String template, Pattern regex, JsonNode node) {
    String id() {
      return node.path("operationId").asText(method + " " + template);
    }
  }

  private static Pattern templateRegex(String template) {
    // {param} 자리는 [^/]+로 바꾸고 나머지는 글자 그대로 맞춘다. 끝에 오는 빈 조각도 남긴다.
    String[] parts = template.split("\\{[^/]+}", -1);
    List<String> quoted = new ArrayList<>();
    for (String part : parts) {
      quoted.add(Pattern.quote(part));
    }
    return Pattern.compile(String.join("[^/]+", quoted));
  }

  private static boolean isNullOrBlank(@Nullable String value) {
    return value == null || value.isBlank();
  }

  private static String trimEnd(String value, char c) {
    int end = value.length();
    while (end > 0 && value.charAt(end - 1) == c) {
      end--;
    }
    return value.substring(0, end);
  }
}
