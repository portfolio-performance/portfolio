# Portfolio Tracker Max

Portfolio Tracker Max is a desktop app for tracking investments, cash accounts, rent, and portfolio performance.

It is a personal edition built on [Portfolio Performance](https://www.portfolio-performance.info).

## What this edition adds

- Rent income, booked as its own transaction type
- An Achievements view under Reports
- A Trading 212 CSV import under **File > Import > Trading 212 (CSV)**
- The Portfolio Tracker Max name, icon, and a simpler visual style

## Import a Trading 212 export

1. In Trading 212, export the account history as CSV.
2. Open the portfolio in Portfolio Tracker Max.
3. Choose **File > Import > Trading 212 (CSV)**.
4. Select one or more CSV files and review the transactions before importing.

The importer reads the Invest history export, including deposits, withdrawals, buys, sells, dividends, interest, card spending, and currency conversions.

## Build

Java 21 and Maven are required.

```bash
export MAVEN_OPTS="-Xmx4g"
mvn -f portfolio-app/pom.xml clean verify -Plocal-dev
```

On Windows, set `JAVA_HOME` to a Java 21 JDK before running the same Maven command.

## License

This project is licensed under the Eclipse Public License 1.0.

Portfolio Tracker Max is based on Portfolio Performance by Andreas Buchen.
See [LICENSE](LICENSE) and the upstream project at [portfolio-performance/portfolio](https://github.com/portfolio-performance/portfolio).
