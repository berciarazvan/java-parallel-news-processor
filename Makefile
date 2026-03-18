JAVAC=javac
JAVA=java
MAIN=Tema1

SOURCES=$(wildcard *.java)
CLASSES=$(SOURCES:.java=.class)

build:
	$(JAVAC) $(SOURCES)

run: build
	$(JAVA) $(MAIN) $(ARGS)

clean:
	rm -f $(CLASSES) all_articles.txt reports.txt keywords_count.txt *.txt
