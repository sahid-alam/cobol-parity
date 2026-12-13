# c2j sandbox / tool image: JDK 21, Maven, Python, Node + the claude CLI, and c2j itself.
#   docker build -t c2j .
#   docker run --rm -e ANTHROPIC_API_KEY -v "$PWD":/work c2j convert /work/cobol -o /work/java
# c2j also uses this image as the disposable sandbox in which an agent's compile/run checks execute
# (`c2j convert --mode agent --sandbox docker`): no network, only the program's workspace mounted.
ARG BASE=public.ecr.aws/docker/library/eclipse-temurin:21-jdk
FROM ${BASE}
RUN apt-get update \
 && apt-get install -y --no-install-recommends python3 python3-venv python3-pip maven nodejs npm ca-certificates \
 && rm -rf /var/lib/apt/lists/*
# optional extra CAs (corporate / TLS-inspecting proxies): drop *.crt files into certs/
COPY certs/ /usr/local/share/ca-certificates/extra/
RUN update-ca-certificates
ENV NODE_EXTRA_CA_CERTS=/etc/ssl/certs/ca-certificates.crt \
    PIP_CERT=/etc/ssl/certs/ca-certificates.crt \
    SSL_CERT_FILE=/etc/ssl/certs/ca-certificates.crt
RUN npm install -g @anthropic-ai/claude-code && npm cache clean --force
WORKDIR /opt/c2j
COPY pyproject.toml ./
COPY c2j ./c2j
RUN python3 -m venv /opt/c2j/.venv && /opt/c2j/.venv/bin/pip install --no-cache-dir . \
 && ln -s /opt/c2j/.venv/bin/c2j /usr/local/bin/c2j
RUN useradd -m -u 10001 agent
USER agent
WORKDIR /work
ENTRYPOINT ["c2j"]
CMD ["--help"]
