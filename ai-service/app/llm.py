from langchain_core.messages import BaseMessage, HumanMessage, SystemMessage
from langchain_openai import ChatOpenAI

from .config import settings
from .errors import ApiError


def llm_available() -> bool:
    return bool(settings.deepseek_api_key)


def get_llm(streaming: bool = False, temperature: float = 0.3) -> ChatOpenAI:
    if not llm_available():
        raise ApiError(6003, "AI 服务不可用（未配置 DEEPSEEK_API_KEY）", 503)
    return ChatOpenAI(
        model=settings.deepseek_model,
        api_key=settings.deepseek_api_key,
        base_url=settings.deepseek_base_url,
        temperature=temperature,
        timeout=90,
        max_retries=1,
        streaming=streaming,
    )


def chat(messages: list[BaseMessage], temperature: float = 0.3) -> tuple[str, int, int]:
    """非流式调用 DeepSeek，返回 (文本, tokensIn, tokensOut)。"""
    try:
        resp = get_llm(temperature=temperature).invoke(messages)
    except ApiError:
        raise
    except Exception as exc:
        raise ApiError(6003, f"AI 服务调用失败：{exc.__class__.__name__}", 503)
    content = resp.content if isinstance(resp.content, str) else str(resp.content)
    usage = getattr(resp, "usage_metadata", None) or {}
    return content.strip(), int(usage.get("input_tokens", 0)), int(usage.get("output_tokens", 0))


def chat_prompt(system: str, user: str, temperature: float = 0.2) -> tuple[str, int, int]:
    return chat([SystemMessage(content=system), HumanMessage(content=user)], temperature)
