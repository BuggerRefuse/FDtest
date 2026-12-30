FROM python:3.12-slim

WORKDIR /app
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1

RUN groupadd --system app && useradd --system --uid 10003 --gid app --no-create-home --shell /usr/sbin/nologin app

COPY requirements.txt .
# 先安装 CPU 版 PyTorch（避免 Linux 默认 wheel 拉取巨大的 CUDA 依赖）
RUN pip install --no-cache-dir torch==2.7.1 --index-url https://download.pytorch.org/whl/cpu \
    && pip install --no-cache-dir -r requirements.txt

COPY --chown=app:app app ./app
COPY --chown=app:app models ./models

# 由 docker compose 注入 DB_HOST/DB_PASSWORD/LLM_API_KEY/CHALLENGES_ROOT 等环境变量
ENV ALGO_PORT=8084
USER app
EXPOSE 8084

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8084"]