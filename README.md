# Portfolio Tracker Max

Portfolio Tracker Max is a Windows desktop app for tracking investments, cash accounts, rent, and portfolio performance.

It is a personal edition of [Portfolio Performance](https://www.portfolio-performance.info). The interface opens in English.

<p align="center">
  <img src="docs/screenshots/logo.png" alt="Portfolio Tracker Max logo" width="128">
</p>

## What this edition adds

- Rent income, booked as its own transaction type
- An Achievements view under Reports
- Trading 212 CSV import under **File > Import > Trading 212 (CSV)**
- The Portfolio Tracker Max name, icon, and a simpler visual style

## Install

<img src="docs/screenshots/install.png" alt="Install Portfolio Tracker Max" width="800">

1. Copy the Portfolio Tracker Max folder to your computer.
2. Open the folder and start `PortfolioTrackerMax.exe`.
3. Java 21 is required. The app opens in English.
4. Create a portfolio, or open an existing XML file.

Keep every file in the same folder. Do not move the executable on its own.

## How the app looks

The welcome screen is the first page after you start the app.

<img src="docs/screenshots/welcome.png" alt="Welcome screen" width="800">

Statement of Assets shows holdings, quotes, and market value. This sample uses fictional securities.

<img src="docs/screenshots/statement-of-assets.png" alt="Statement of Assets" width="800">

Payments shows dividends, interest, and monthly rent. City Apartment in the sample receives 985.00 each month.

<img src="docs/screenshots/payments.png" alt="Payments view with rent" width="800">

Achievements tracks milestones such as the first deposit, the first purchase, and the first rent payment.

<img src="docs/screenshots/achievements.png" alt="Achievements view" width="800">

## Import a Trading 212 export

1. In Trading 212, export the account history as CSV.
2. Open the portfolio in Portfolio Tracker Max.
3. Choose **File > Import > Trading 212 (CSV)**.
4. Select one or more CSV files and review the transactions before importing.

The importer reads the Invest history export, including deposits, withdrawals, buys, sells, dividends, interest, card spending, and currency conversions.

## Sample portfolio

A fictional sample is included at [docs/Sample-Portfolio.xml](docs/Sample-Portfolio.xml). It contains Everyday Cash, Savings, Northwind Global ETF, Harbor Industrial, and City Apartment, with monthly rent in 2026.

Open it with **File > Open**.

## Build

Java 21 and Maven are required.

```bash
export MAVEN_OPTS="-Xmx4g"
mvn -f portfolio-app/pom.xml clean verify -Plocal-dev
```

On Windows, set `JAVA_HOME` to a Java 21 JDK before running the same Maven command.

The product launches with `-nl en`, so a new build starts in English.

## License

This project is licensed under the Eclipse Public License 1.0.

Portfolio Tracker Max is based on Portfolio Performance by Andreas Buchen.
See [LICENSE](LICENSE) and the upstream project at [portfolio-performance/portfolio](https://github.com/portfolio-performance/portfolio).
