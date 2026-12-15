FROM python:3.12-slim
# OCR (S3-A1) : Tesseract avec le français, l'arabe et l'anglais
RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-fra tesseract-ocr-ara tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/*
# pytesseract passe par des fichiers temporaires : les garder en mémoire (RAM), jamais sur le disque du conteneur
ENV TMPDIR=/dev/shm
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY main.py proof_verify.py ./
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
