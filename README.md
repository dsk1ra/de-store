# DE-Store

Distributed store management system for a nationwide retail chain.

Coursework for SET10101 Software Architecture at Edinburgh Napier University.

The system coordinates price control, inventory, loyalty, finance approval and reporting
across retail branches. It is built as event-driven microservices: each service owns its
data, and they talk over a message broker rather than calling each other directly.

## Building

    mvn clean package

## Running

    docker compose -f docker/docker-compose.yml up -d
