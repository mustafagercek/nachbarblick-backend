# Shared by the other scripts, not a script of its own. They load it from the project folder: source scripts/lib.sh

# Starts the database if needed and waits until it answers
start_db() {
    echo "Starting the database ..."
    docker compose up --detach
    # During its first start PostgreSQL restarts once. Only afterwards it answers on the network
    for attempt in {1..60}; do
        docker compose exec -T db pg_isready --quiet --host 127.0.0.1 && return
        sleep 1
    done
    echo "The database did not start, see: docker compose logs db" >&2
    exit 1
}

# Runs SQL from the input in the development database, all or nothing. Stops at the first error
run_sql() {
    docker compose exec -T db sh -c \
        'exec psql --no-psqlrc --quiet --tuples-only --no-align --single-transaction --file - --set ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" "$@"' psql "$@"
}
