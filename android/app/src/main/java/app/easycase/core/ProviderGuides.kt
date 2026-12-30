package app.easycase.core

/** Beginner-friendly quick links and step-by-step tutorials for model provider configuration. */
data class ProviderGuide(
    val keyUrl: String = "",
    val docsUrl: String = "",
    val recommendedModels: List<String> = emptyList(),
    val tutorial: String = "",
)

/** A saved API key from another provider profile that may share the same platform. */
data class SavedProviderKey(
    val label: String,
    val presetId: String,
    val baseUrl: String,
    val key: String,
)

object ProviderGuides {
    private fun hostOf(url: String): String {
        var u = url.trim().lowercase()
        if (u.contains("://")) u = u.substringAfter("://")
        return u.substringBefore('/').substringBefore(':').trim()
    }

    private fun family(id: String): String = when {
        id == "deepseek-ocr-local" -> "deepseek-ocr-local"
        id == "deepseek" || id.startsWith("deepseek-ocr") -> "deepseek"
        id == "qwen" || id.startsWith("bailian") -> "dashscope"
        id == "siliconflow" || id == "deepseek-ocr-siliconflow" -> "siliconflow"
        id == "glm" -> "zhipu"
        id == "kimi" -> "moonshot"
        else -> id
    }

    /** True when two provider configs belong to the same platform and usually share one API key. */
    fun samePlatform(presetIdA: String, baseUrlA: String, presetIdB: String, baseUrlB: String): Boolean {
        if (presetIdA == "system" || presetIdB == "system") return presetIdA == presetIdB
        if (presetIdA.isNotBlank() && presetIdA == presetIdB) return true
        val ha = hostOf(baseUrlA)
        val hb = hostOf(baseUrlB)
        if (ha.isNotBlank() && hb.isNotBlank()) return ha == hb
        if (presetIdA.isBlank() || presetIdB.isBlank() || presetIdA == "custom" || presetIdB == "custom") return false
        return family(presetIdA) == family(presetIdB)
    }

    private const val COMMON_STEPS =
        "通用步骤：1. 打开服务商官网并注册/登录；2. 进入「API Key / 密钥管理」创建密钥并复制；3. 回到本页粘贴 API Key；" +
            "4. 模型名称可点击上方「推荐模型」填入，或按平台文档自行填写你账号可用的模型；5. 点击「测试连接」确认可用后保存。"

    fun forId(id: String): ProviderGuide = when {
        id == "deepseek" -> ProviderGuide(
            keyUrl = "https://platform.deepseek.com/api_keys",
            docsUrl = "https://api-docs.deepseek.com/zh-cn/",
            recommendedModels = listOf("deepseek-chat", "deepseek-reasoner"),
            tutorial = "DeepSeek 配置教程：\n1. 打开 DeepSeek 开放平台（platform.deepseek.com）注册并登录。\n2. 左侧进入「API keys」，创建新的 API Key 并复制（只显示一次）。\n3. 回到本页粘贴到 API Key；接口地址保持 https://api.deepseek.com/v1。\n4. 模型推荐 deepseek-chat（通用对话）或 deepseek-reasoner（推理），也可填写账号支持的其他模型名。\n5. 点击「测试连接」通过后保存。DeepSeek OCR 也可使用同一配置。",
        )
        id == "qwen" || id == "bailian-ocr" || id == "bailian-vl" -> ProviderGuide(
            keyUrl = "https://bailian.console.aliyun.com/?apiKey=1",
            docsUrl = "https://help.aliyun.com/zh/model-studio/get-api-key",
            recommendedModels = when (id) {
                "bailian-ocr" -> listOf("qwen-vl-ocr-latest")
                "bailian-vl" -> listOf("qwen-vl-max-latest", "qwen-vl-plus")
                else -> listOf("qwen-plus", "qwen-turbo", "qwen-max")
            },
            tutorial = "阿里云百炼配置教程：\n1. 打开阿里云百炼控制台并登录（需完成实名认证并开通百炼服务）。\n2. 进入「API-KEY」页面，创建并复制 API Key。\n3. 回到本页粘贴 API Key；接口地址保持 https://dashscope.aliyuncs.com/compatible-mode/v1。\n4. 文本模型推荐 qwen-plus / qwen-turbo；OCR 推荐 qwen-vl-ocr-latest；也可按控制台模型列表自行填写。\n5. 点击「测试连接」通过后保存。",
        )
        id == "glm" -> ProviderGuide(
            keyUrl = "https://bigmodel.cn/usercenter/apikeys",
            docsUrl = "https://open.bigmodel.cn/dev/api",
            recommendedModels = listOf("glm-4-flash", "glm-4-plus"),
            tutorial = "智谱 GLM 配置教程：\n1. 打开智谱开放平台（bigmodel.cn）注册并登录。\n2. 进入「API 密钥」页面创建并复制 API Key。\n3. 回到本页粘贴 API Key；接口地址保持 https://open.bigmodel.cn/api/paas/v4。\n4. 模型推荐 glm-4-flash（免费/低价）或 glm-4-plus，也可按文档填写其他模型。\n5. 点击「测试连接」通过后保存。",
        )
        id == "kimi" -> ProviderGuide(
            keyUrl = "https://platform.moonshot.cn/console/api-keys",
            docsUrl = "https://platform.moonshot.cn/docs/guide/more-faq",
            recommendedModels = listOf("moonshot-v1-8k", "moonshot-v1-32k"),
            tutorial = "Kimi（月之暗面）配置教程：\n1. 打开 Moonshot 开放平台（platform.moonshot.cn）注册并登录。\n2. 进入「API Key 管理」创建密钥并复制。\n3. 回到本页粘贴 API Key；接口地址保持 https://api.moonshot.cn/v1。\n4. 模型推荐 moonshot-v1-8k / moonshot-v1-32k，也可按文档填写平台当前可用模型。\n5. 点击「测试连接」通过后保存。",
        )
        id == "siliconflow" || id == "deepseek-ocr-siliconflow" -> ProviderGuide(
            keyUrl = "https://cloud.siliconflow.cn/account/ak",
            docsUrl = "https://docs.siliconflow.cn/",
            recommendedModels = if (id == "deepseek-ocr-siliconflow") listOf("deepseek-ai/DeepSeek-OCR") else listOf("deepseek-ai/DeepSeek-V3", "Qwen/Qwen2.5-7B-Instruct"),
            tutorial = "硅基流动配置教程：\n1. 打开硅基流动控制台（cloud.siliconflow.cn）注册/登录。\n2. 进入「API 密钥」页面新建并复制密钥。\n3. 回到本页粘贴 API Key；接口地址保持 https://api.siliconflow.cn/v1。\n4. 模型可在「模型广场」查看并复制模型名称填入；OCR 推荐 deepseek-ai/DeepSeek-OCR。\n5. 点击「测试连接」通过后保存。",
        )
        id == "deepseek-ocr-modelscope" -> ProviderGuide(
            keyUrl = "https://modelscope.cn/my/myaccesstoken",
            docsUrl = "https://modelscope.cn/docs/model-service/API-Inference/intro",
            recommendedModels = listOf("deepseek-ai/DeepSeek-OCR"),
            tutorial = "魔搭 ModelScope 配置教程：\n1. 打开魔搭社区（modelscope.cn）注册并绑定阿里云账号。\n2. 进入「个人中心 → 访问令牌」创建并复制 API Token。\n3. 回到本页粘贴 Token；接口地址保持 https://api-inference.modelscope.cn/v1。\n4. OCR 模型推荐 deepseek-ai/DeepSeek-OCR。\n5. 保存后选择该配置使用。",
        )
        id == "deepseek-ocr-local" || id == "deepseek-ocr" -> ProviderGuide(
            keyUrl = "",
            docsUrl = "https://github.com/deepseek-ai/DeepSeek-OCR",
            recommendedModels = listOf("deepseek-ai/DeepSeek-OCR"),
            tutorial = "本地 vLLM 部署教程：\n1. 在电脑或服务器按 DeepSeek-OCR 官方仓库说明安装 vLLM 并启动：vllm serve deepseek-ai/DeepSeek-OCR。\n2. 确保手机与电脑在同一局域网或服务可公网访问。\n3. 接口地址填 http://电脑IP:8000/v1（本机模拟器可用 127.0.0.1）；API Key 可留空。\n4. 模型填 deepseek-ai/DeepSeek-OCR，并选择提示词模式。",
        )
        id == "system" -> ProviderGuide(tutorial = "系统语音识别无需配置 API Key：直接保存即可使用；如系统未安装语音服务，请安装或改用在线语音服务商。")
        else -> ProviderGuide(tutorial = COMMON_STEPS)
    }
}
