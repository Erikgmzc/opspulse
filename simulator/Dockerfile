FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1


WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

RUN addgroup --system opspulse && adduser --system --ingroup opspulse opspulse
COPY simulator.py .
RUN chown -R opspulse:opspulse /app

USER opspulse

CMD ["python","simulator.py"]