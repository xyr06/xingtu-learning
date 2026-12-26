FROM debian:bookworm-slim

RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
       libreoffice-writer libreoffice-impress libreoffice-calc fonts-noto-cjk fonts-liberation2 fontconfig coreutils \
    && fc-cache -f \
    && apt-get clean

ENV HOME=/tmp SAL_USE_VCLPLUGIN=svp
USER 65534:65534
WORKDIR /tmp
