FROM golang:1.24-alpine AS builder
WORKDIR /src
COPY go.mod .
COPY *.go .
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /abyss-relay .

FROM alpine:3.21
RUN adduser -D -H -s /sbin/nologin abyss
COPY --from=builder /abyss-relay /usr/local/bin/abyss-relay
USER abyss
EXPOSE 25569 25570 8080
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://127.0.0.1:8080/healthz || exit 1
ENTRYPOINT ["/usr/local/bin/abyss-relay"]
