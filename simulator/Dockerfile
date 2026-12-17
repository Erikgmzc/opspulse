FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1


WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

RUN apk upgrade --no-cache \
    && addgroup -S opspulse \
    && adduser -S opspulse -G opspulse
COPY --from=build /app/target/opspulse-api.jar app.jar
RUN chown opspulse:opspulse app.jar
RUN apt-get update && apt-get upgrade -y --no-install-recommends && rm -rf /var/lib/apt/lists/*

USER opspulse

CMD ["python","simulator.py"]