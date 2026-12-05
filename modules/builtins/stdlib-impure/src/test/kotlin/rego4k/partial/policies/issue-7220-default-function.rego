# query: data.filters.include
package filters

include if cheap(input.fruits)

default cheap(_) := true

cheap(f) if f.price < 100
