# The full Python image (not -slim): osmium needs libexpat, which -slim lacks.
FROM python:3.13
RUN pip install --no-cache-dir osmium==4.3.2
WORKDIR /app
COPY index/ /app/index/
COPY scripts/fetch.py scripts/manifest.py /app/
COPY regions.json sources.json /app/
ENTRYPOINT ["python3"]
