package io.github.ktor_batterypack.gradle.ksp

import tools.jackson.dataformat.yaml.YAMLMapper

object MetadataWriter {

    private val yamlMapper: YAMLMapper = YAMLMapper.builder().build()

    fun writeYaml(metadata: ConfigMetadata): String {
        val schema = buildJsonSchema(metadata)
        return yamlMapper.writerWithDefaultPrettyPrinter().writeValueAsString(schema)
    }

    private fun buildJsonSchema(metadata: ConfigMetadata): Map<String, Any> {
        val root = linkedMapOf<String, Any>(
            "\$schema" to "https://json-schema.org/draft/2020-12/schema",
            "type" to "object",
            "properties" to linkedMapOf<String, Any>()
        )

        val groupTypeByName = metadata.groups.associate { it.name to it.type }

        @Suppress("UNCHECKED_CAST")
        val rootProps = root["properties"] as MutableMap<String, Any>

        val propertyNodes = metadata.properties.sortedBy { it.name }

        propertyNodes.forEach { prop ->
            val parts = prop.name.split(".")
            var current: MutableMap<String, Any> = rootProps
            for (i in 0 until parts.size - 1) {
                val part = parts[i]
                @Suppress("UNCHECKED_CAST")
                val child = current.getOrPut(part) {
                    buildObjectSchema(parts.take(i + 1).joinToString("."), groupTypeByName)
                } as MutableMap<String, Any>
                @Suppress("UNCHECKED_CAST")
                current = child["properties"] as MutableMap<String, Any>
            }

            val leafName = parts.last()
            current[leafName] = schemaLeaf(prop)
        }

        metadata.groups.forEach { group ->
            val parts = group.name.split(".")
            var current: MutableMap<String, Any> = rootProps
            for (i in 0 until parts.size - 1) {
                val part = parts[i]
                @Suppress("UNCHECKED_CAST")
                val child = current.getOrPut(part) {
                    buildObjectSchema(parts.take(i + 1).joinToString("."), groupTypeByName)
                } as MutableMap<String, Any>
                @Suppress("UNCHECKED_CAST")
                current = child["properties"] as MutableMap<String, Any>
            }
            val groupName = parts.last()
            current.getOrPut(groupName) {
                buildObjectSchema(group.name, groupTypeByName)
            }
        }

        return root
    }

    private fun buildObjectSchema(name: String, groupTypeByName: Map<String, String>): LinkedHashMap<String, Any> {
        val schema = linkedMapOf<String, Any>(
            "type" to "object",
            "properties" to linkedMapOf<String, Any>()
        )
        val fullType = groupTypeByName[name]
        if (fullType != null) {
            schema["description"] = fullType
        }
        return schema
    }

    private fun schemaLeaf(prop: ConfigProperty): Map<String, Any> {
        val result = linkedMapOf<String, Any>()

        if (prop.enumValues != null) {
            result["type"] = "string"
            result["enum"] = prop.enumValues
        } else {
            result.putAll(typeSchema(prop.type))
        }

        if (prop.description != null) {
            result["description"] = prop.description
        }

        return result
    }

    private fun typeSchema(javaType: String): Map<String, Any> {
        val schema = linkedMapOf<String, Any>("type" to mapTypeToJsonSchemaType(javaType))
        val args = extractGenericArgs(javaType)
        when {
            javaType.startsWith("java.util.List") || javaType.startsWith("java.util.Set") ->
                args.firstOrNull()?.let { schema["items"] = typeSchema(it) }

            javaType.startsWith("java.util.Map") ->
                args.getOrNull(1)?.let { schema["additionalProperties"] = typeSchema(it) }
        }
        return schema
    }

    private fun mapTypeToJsonSchemaType(javaType: String): String = when {
        javaType == "java.lang.String" -> "string"
        javaType == "java.lang.Integer" -> "integer"
        javaType == "java.lang.Long" -> "integer"
        javaType == "java.lang.Boolean" -> "boolean"
        javaType == "java.lang.Double" -> "number"
        javaType == "java.lang.Float" -> "number"
        javaType == "java.time.Duration" -> "string"
        javaType == "kotlin.time.Duration" -> "string"
        javaType.startsWith("java.util.List") -> "array"
        javaType.startsWith("java.util.Set") -> "array"
        javaType.startsWith("java.util.Map") -> "object"
        else -> "object"
    }

    private fun extractGenericArgs(javaType: String): List<String> {
        val start = javaType.indexOf('<')
        val end = javaType.lastIndexOf('>')
        if (start == -1 || end == -1) return emptyList()

        val args = mutableListOf<String>()
        var depth = 0
        var argStart = start + 1
        for (i in argStart until end) {
            when (javaType[i]) {
                '<' -> depth++
                '>' -> depth--
                ',' -> if (depth == 0) {
                    args.add(javaType.substring(argStart, i).trim())
                    argStart = i + 1
                }
            }
        }
        args.add(javaType.substring(argStart, end).trim())
        return args
    }
}
