FROM python:3.12-slim
WORKDIR /app
COPY aurora.py .
USER 65534:65534
ENV PORT=8080
EXPOSE 8080
CMD ["python", "-u", "aurora.py"]
