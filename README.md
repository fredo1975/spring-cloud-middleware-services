#pour docker builder le projet
docker-compose up --build -d

pour docker builder dvdtheque-service
docker compose build --no-cache dvdtheque-service

docker compose build tmdb-service && docker compose up -d --force-recreate --no-deps tmdb-service
docker compose logs -f --tail 100 tmdb-service

docker compose build allocine-service && docker compose up -d --force-recreate --no-deps allocine-service


docker compose build batch-service && docker compose up -d --force-recreate --no-deps batch-service
docker compose logs -f --tail 100 batch-service

docker compose build config-service && docker compose up -d --force-recreate --no-deps config-service

docker compose build discovery-service && docker compose up -d --force-recreate --no-deps discovery-service

docker compose --progress=plain build dvdtheque-service

#pour tagger une image d'un service config-service ou discovery-service ou gateway-service
docker build -t discovery_service_spring_v3:1.0.0 discovery-service/.

#pour tagger une image des autres services
docker build -t dvdtheque_allocine_service_spring_v3:1.0.0 -f dvdtheque-allocine-service/Dockerfile .