FROM python:3.13-alpine
WORKDIR /app
COPY server.py .
# COPY keeps the file's mode from the host, which may be owner-only (scp to a NAS); the
# unprivileged user needs to read it. A named volume copies /data's owner from the image.
RUN chmod 644 server.py && adduser -D -u 10001 ifsync && mkdir /data && chown ifsync /data
ENV IF_SYNC_DB=/data/sync.db IF_SYNC_PORT=8080 PYTHONUNBUFFERED=1
VOLUME /data
EXPOSE 8080
USER ifsync
CMD ["python3", "server.py"]
