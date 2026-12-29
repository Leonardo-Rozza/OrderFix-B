# Daily copy of the database. Same PostgreSQL as production: pg_dump refuses a newer server.
FROM postgres:18.7
RUN apt-get update \
    && apt-get install -y --no-install-recommends age ca-certificates curl rclone \
    && rm -rf /var/lib/apt/lists/*
COPY copiar.sh comprobar.sh /usr/local/bin/
RUN chmod 755 /usr/local/bin/copiar.sh /usr/local/bin/comprobar.sh
USER postgres
ENTRYPOINT []
CMD ["/usr/local/bin/copiar.sh"]
