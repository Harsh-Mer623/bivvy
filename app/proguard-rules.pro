# ---- Attributes the reflection-based pieces below depend on ----------------------------
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# ---- LiteRT-LM -------------------------------------------------------------------------
# JNI entry points of the native bridge: renaming would break native <-> Kotlin calls.
-keep class com.google.ai.edge.litertlm.** { *; }
# ToolSet classes are introspected at runtime (@Tool / @ToolParam methods become the tool
# schema the model sees); R8 must not rename or strip those methods or their parameter names.
-keep class * implements com.google.ai.edge.litertlm.ToolSet { *; }
-keep class com.mcplocal.app.tools.** { *; }
-keep class com.mcplocal.app.memory.MemoryToolSet { *; }

# ---- Gson-persisted models --------------------------------------------------------------
# Gson maps JSON <-> fields by name. Renaming fields would make every stored file
# (settings, memories, chat history, MCP servers) unreadable after an update.
-keep class com.mcplocal.app.data.** { *; }
-keep class com.mcplocal.app.mcp.McpServer { *; }
-keep class com.mcplocal.app.mcp.McpServerState { *; }

# ---- MCP Kotlin SDK / Ktor / logging ----------------------------------------------------
# kotlinx.serialization, Ktor and coroutines ship their own consumer rules; these cover the
# optional logging backends the MCP SDK references but this app does not bundle.
-dontwarn org.slf4j.**
-dontwarn io.github.oshai.kotlinlogging.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**

# ---- Services/receivers are referenced from the manifest; AGP generates keeps for those. ----

# ---- androidx.security-crypto / Tink (legacy hf_secure_prefs migration) -----------------
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
