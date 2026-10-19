package com.learnrun.support

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.networknt.schema.JsonMetaSchema
import com.networknt.schema.JsonSchema
import com.networknt.schema.JsonSchemaFactory
import com.networknt.schema.NonValidationKeyword
import com.networknt.schema.SchemaValidatorsConfig
import com.networknt.schema.SpecVersion
import org.springframework.test.web.servlet.MvcResult
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * `specs/001-foundation/contracts/openapi.yaml`(OpenAPI 3.1)로 요청·응답 본문을 검사한다.
 * 3.1 schema는 JSON Schema 2020-12라 networknt validator로 그대로 검사한다(type: [x, 'null'], const 포함).
 * 경로는 servers[0]의 base path(/api/v1)를 뺀 뒤 paths 템플릿과 맞춘다.
 */
class OpenApiContractValidator(
    specPath: Path = defaultSpecPath(),
) {
    private val mapper = ObjectMapper()
    private val root: JsonNode = ObjectMapper(YAMLFactory()).readTree(Files.readString(specPath))
    private val basePath: String =
        URI(
            root
                .path("servers")
                .path(0)
                .path("url")
                .asText("/"),
        ).path.trimEnd('/')

    // components는 참조 해석용으로 넣은 키라 검증 keyword가 아니다.
    private val factory =
        JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012) { builder ->
            builder.metaSchema(JsonMetaSchema.builder(JsonMetaSchema.getV202012()).keyword(NonValidationKeyword("components")).build())
        }
    private val config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build()
    private val schemas = ConcurrentHashMap<String, JsonSchema>()
    private val operations: List<Operation> =
        root.path("paths").properties().flatMap { (template, item) ->
            item.properties().filter { (method, _) -> method in HTTP_METHODS }.map { (method, op) ->
                Operation(method.uppercase(), template, templateRegex(template), op)
            }
        }

    val version: String = root.path("info").path("version").asText()

    fun validateRequest(
        method: String,
        uri: String,
        body: String?,
    ): List<String> {
        val op = find(method, uri) ?: return listOf("$method $uri is not in the contract")
        val requestBody = resolve(op.node.path("requestBody"))
        if (requestBody.isMissingNode) {
            return if (body.isNullOrBlank()) emptyList() else listOf("${op.id}: request body is not allowed")
        }
        if (body.isNullOrBlank()) {
            return if (requestBody.path("required").asBoolean(false)) listOf("${op.id}: request body is required") else emptyList()
        }
        val schema = requestBody.path("content").path(JSON).path("schema")
        return validate("${op.id} request", schema, body)
    }

    fun validateResponse(
        method: String,
        uri: String,
        status: Int,
        body: String?,
    ): List<String> {
        val op = find(method, uri) ?: return listOf("$method $uri is not in the contract")
        val responses = op.node.path("responses")
        val response = resolve(responses.path(status.toString()).takeUnless { it.isMissingNode } ?: responses.path("default"))
        if (response.isMissingNode) return listOf("${op.id}: status $status is not documented")
        val schema = response.path("content").path(JSON).path("schema")
        if (schema.isMissingNode) {
            return if (body.isNullOrBlank()) emptyList() else listOf("${op.id} $status: response body is not allowed")
        }
        if (body.isNullOrBlank()) return listOf("${op.id} $status: response body is required")
        return validate("${op.id} $status response", schema, body)
    }

    /** components/schemas의 이름 하나로 검사한다. */
    fun validateSchema(
        name: String,
        json: String,
    ): List<String> = validate(name, mapper.createObjectNode().put("\$ref", "#/components/schemas/$name"), json)

    /** MockMvc 결과의 요청·응답을 모두 검사하고 위반이 있으면 실패시킨다. */
    fun assertValid(result: MvcResult) {
        val request = result.request
        val uri = request.requestURI
        val violations =
            validateRequest(request.method!!, uri!!, request.contentAsString) +
                validateResponse(request.method!!, uri, result.response.status, result.response.contentAsString)
        check(violations.isEmpty()) { "OpenAPI $version contract violations:\n" + violations.joinToString("\n") }
    }

    /** 응답만 검사한다. 일부러 계약을 어긴 요청의 오류 응답 형식을 볼 때 쓴다. */
    fun assertValidResponse(result: MvcResult) {
        val request = result.request
        val violations = validateResponse(request.method!!, request.requestURI!!, result.response.status, result.response.contentAsString)
        check(violations.isEmpty()) { "OpenAPI $version contract violations:\n" + violations.joinToString("\n") }
    }

    fun operationId(
        method: String,
        uri: String,
    ): String? = find(method, uri)?.id

    private fun validate(
        label: String,
        schemaNode: JsonNode,
        json: String,
    ): List<String> {
        val instance =
            try {
                mapper.readTree(json)
            } catch (e: Exception) {
                return listOf("$label: body is not JSON")
            }
        return schema(schemaNode).validate(instance).map { "$label: ${it.message}" }.sorted()
    }

    // 하위 schema의 #/components/... 참조가 풀리도록 components를 함께 넣은 문서로 만든다.
    private fun schema(node: JsonNode): JsonSchema =
        schemas.computeIfAbsent(node.toString()) {
            val document = (node.deepCopy<JsonNode>() as ObjectNode)
            document.set<JsonNode>("components", root.path("components"))
            factory.getSchema(document, config)
        }

    private fun resolve(node: JsonNode): JsonNode {
        val ref = node.path("\$ref")
        if (!ref.isTextual) return node
        return root.at(ref.asText().removePrefix("#"))
    }

    private fun find(
        method: String,
        uri: String,
    ): Operation? {
        if (!uri.startsWith(basePath)) return null
        val path = uri.removePrefix(basePath)
        return operations.firstOrNull { it.method == method.uppercase() && it.regex.matches(path) }
    }

    private data class Operation(
        val method: String,
        val template: String,
        val regex: Regex,
        val node: JsonNode,
    ) {
        val id: String get() = node.path("operationId").asText("$method $template")
    }

    companion object {
        private const val JSON = "application/json"
        private val HTTP_METHODS = setOf("get", "put", "post", "delete", "patch", "head", "options")

        val shared: OpenApiContractValidator by lazy { OpenApiContractValidator() }

        fun defaultSpecPath(): Path =
            System.getProperty("learnrun.openapi.path")?.let { Path.of(it) }
                ?: Path.of("..", "specs", "001-foundation", "contracts", "openapi.yaml")

        private fun templateRegex(template: String): Regex =
            Regex(
                template
                    .split(Regex("""\{[^/]+}"""))
                    .joinToString("[^/]+") { Regex.escape(it) },
            )
    }
}
