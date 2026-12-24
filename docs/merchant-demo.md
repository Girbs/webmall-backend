# Local merchant demo

Run from the backend repository with Java 17. The existing merchant frontend needs a production build before the combined server can serve it.

```sh
(cd ../webmall-marchant && npm run build)
./mvnw package
java -jar target/webmall-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev,demo --server.address=127.0.0.1 --server.port=8090 "--spring.web.resources.static-locations=file:$PWD/../webmall-marchant/build/"
```

Open http://127.0.0.1:8090/ and select all branches for company totals. The development profile uses the existing demo owner. For frontend development, the merchant server on port 3001 also proxies to port 8090.

The demo profile uses the local H2 file in `.merchant-demo/`. The first launch creates Algo Leaders and 60 days of synthetic trading activity. Later launches keep the existing data, including manual changes. Only one process can open this file at a time. Never enable the development profile on a public server.

The sample tax rate is 5% and the currency is CAD. Online orders originate from the main branch, counter sales use the downtown store, and the warehouse supplies transfers. Its cycle count includes a 10-unit shortage and a 3-unit surplus. One draft reception, an in-transit transfer, unpaid orders and partial shipments remain available to process. The voided payment is excluded from collection totals. Dates on historical transactions reflect the sample trading period, while audit timestamps record the actual import.
