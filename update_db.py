import os
import re

filepath = 'app/src/main/java/com/homework/clock/data/HomeworkDatabase.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

content = content.replace('version = 1', 'version = 2')
content = content.replace('HomeworkDatabase::class.java,\n                    "homework_database"\n                )', 'HomeworkDatabase::class.java,\n                    "homework_database"\n                ).fallbackToDestructiveMigration()')

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)
