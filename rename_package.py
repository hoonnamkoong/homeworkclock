import os
import shutil

# 1. Update strings.xml
strings_path = 'app/src/main/res/values/strings.xml'
with open(strings_path, 'r', encoding='utf-8') as f:
    content = f.read()
content = content.replace('Homework Clock', 'Study Clock')
with open(strings_path, 'w', encoding='utf-8') as f:
    f.write(content)

# 2. Update build.gradle.kts
build_path = 'app/build.gradle.kts'
with open(build_path, 'r', encoding='utf-8') as f:
    content = f.read()
content = content.replace('com.homework.clock', 'com.study.clock')
with open(build_path, 'w', encoding='utf-8') as f:
    f.write(content)

# 3. Move folders and replace package names
base_dirs = [
    'app/src/main/java',
    'app/src/androidTest/java',
    'app/src/test/java'
]

for base_dir in base_dirs:
    old_dir = os.path.join(base_dir, 'com', 'homework', 'clock')
    new_dir = os.path.join(base_dir, 'com', 'study', 'clock')
    
    if os.path.exists(old_dir):
        os.makedirs(new_dir, exist_ok=True)
        # Move all contents from old_dir to new_dir
        for item in os.listdir(old_dir):
            shutil.move(os.path.join(old_dir, item), new_dir)
        # remove old directories if empty
        try:
            os.rmdir(old_dir)
            os.rmdir(os.path.join(base_dir, 'com', 'homework'))
        except OSError:
            pass

# 4. Search and Replace in all .kt and .xml files
for root, dirs, files in os.walk('app'):
    for file in files:
        if file.endswith('.kt') or file.endswith('.xml'):
            filepath = os.path.join(root, file)
            with open(filepath, 'r', encoding='utf-8') as f:
                content = f.read()
            if 'com.homework.clock' in content:
                content = content.replace('com.homework.clock', 'com.study.clock')
                with open(filepath, 'w', encoding='utf-8') as f:
                    f.write(content)
