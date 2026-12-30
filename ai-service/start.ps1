# 启动 AI 服务（FastAPI + LangGraph + DeepSeek + Qdrant）
# 用法：在 ai-service 目录执行  .\start.ps1
conda run --no-capture-output -n kymath-ai python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
