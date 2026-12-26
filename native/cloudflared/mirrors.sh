R(){ go mod edit -replace "$1=$2@$3"; }
for p in crypto:v0.55.0 net:v0.58.0 sync:v0.22.0 sys:v0.47.0 term:v0.45.0 arch:v0.4.0 oauth2:v0.36.0 text:v0.41.0; do R golang.org/x/${p%:*} github.com/golang/${p%:*} ${p#*:}; done
O=github.com/open-telemetry
for m in otel otel/sdk otel/trace otel/metric otel/exporters/otlp/otlptrace; do s=${m#otel}; R go.opentelemetry.io/$m $O/opentelemetry-go$s v1.45.0; done
R go.opentelemetry.io/proto/otlp $O/opentelemetry-proto-go/otlp v1.11.0
R go.opentelemetry.io/contrib/propagators $O/opentelemetry-go-contrib/propagators v0.22.0
R go.opentelemetry.io/auto/sdk $O/opentelemetry-go-instrumentation/sdk v1.2.1
R go.uber.org/automaxprocs github.com/uber-go/automaxprocs v1.6.0
R go.uber.org/mock github.com/uber-go/mock v0.5.2
R google.golang.org/protobuf github.com/protocolbuffers/protobuf-go v1.36.11
R google.golang.org/grpc github.com/grpc/grpc-go v1.83.2
for m in api rpc; do R google.golang.org/genproto/googleapis/$m github.com/googleapis/go-genproto/googleapis/$m v0.0.0-20260720211330-0afa2a65878a; done
R nhooyr.io/websocket github.com/nhooyr/websocket v1.8.7
R zombiezen.com/go/capnproto2 github.com/capnproto/go-capnproto2 v2.18.0+incompatible
R gopkg.in/natefinch/lumberjack.v2 github.com/natefinch/lumberjack v2.0.0+incompatible
