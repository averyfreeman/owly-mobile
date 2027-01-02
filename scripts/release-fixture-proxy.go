// Command release-fixture-proxy terminates TLS (including WebSocket upgrades)
// in front of a loopback Owly fixture gateway during Android release QA.
//
// Usage:
//
//	proxy BACKEND_PORT CERT KEY ADDRESS_FILE
package main

import (
	"crypto/tls"
	"log"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"time"
)

func main() {
	if len(os.Args) != 5 {
		log.Fatal("usage: proxy BACKEND_PORT CERT KEY ADDRESS_FILE")
	}
	target := &url.URL{Scheme: "http", Host: "127.0.0.1:" + os.Args[1]}
	proxy := &httputil.ReverseProxy{
		Rewrite: func(request *httputil.ProxyRequest) {
			request.SetURL(target)
			request.SetXForwarded()
		},
		ErrorHandler: func(writer http.ResponseWriter, _ *http.Request, _ error) {
			http.Error(writer, "fixture gateway unavailable", http.StatusBadGateway)
		},
	}
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		log.Fatal(err)
	}
	if err := os.WriteFile(os.Args[4], []byte(listener.Addr().String()), 0600); err != nil {
		log.Fatal(err)
	}
	server := &http.Server{
		Handler:           proxy,
		ReadHeaderTimeout: 5 * time.Second,
		TLSConfig:         &tls.Config{MinVersion: tls.VersionTLS12},
	}
	log.Fatal(server.ServeTLS(listener, os.Args[2], os.Args[3]))
}
