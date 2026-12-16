FROM python:3.12-slim
WORKDIR /app
# LOCAL_EMBEDDINGS=true instala fastembed (requirements-local.txt) para EMBED_PROVIDER=local.
# Por defecto no: los embeddings van por API y la imagen entra en 512 MB de RAM (Render free).
ARG LOCAL_EMBEDDINGS=false
COPY requirements.txt requirements-local.txt ./
RUN if [ "$LOCAL_EMBEDDINGS" = "true" ]; then pip install --no-cache-dir -r requirements-local.txt; \
    else pip install --no-cache-dir -r requirements.txt; fi
COPY . .
EXPOSE 8000
# Render inyecta PORT; en Docker Compose queda 8000.
CMD ["sh", "-c", "uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8000}"]
