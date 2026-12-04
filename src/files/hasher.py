import hashlib
import os
import tqdm

def hash_file_md5(file_path, chunk_size=65536):
    md5 = hashlib.md5()
    try:
        with open(file_path, 'rb') as f:
            while chunk := f.read(chunk_size):
                md5.update(chunk)
    except Exception as e:
        print(f"Error occurred while hashing file: {e}")
        return None
    return md5.hexdigest()

def hash_directory_md5(root_dir):
    for dirpath, _, filenames in os.walk(root_dir):
        for filename in filenames:
            file_path = os.path.join(dirpath, filename)
            file_hash = hash_file_md5(file_path)
            yield file_hash, file_path

def hash_files_to_index(root_dir, index_dir='index', key_size=2):
    os.makedirs(index_dir, exist_ok=True)
    total_file_count = sum(len(filenames) for _, _, filenames in os.walk(root_dir))
    for file_hash, file_path in tqdm.tqdm(hash_directory_md5(root_dir), desc="Hashing files", total=total_file_count):
        if not file_hash:
            continue  # Skip files that couldn't be hashed
        key = file_hash[:key_size]  # Use the first N characters of the hash as a key
        filename = os.path.join(index_dir, f"{key}.txt")
        with open(filename, 'a') as f:
            f.write(f"{file_hash} - {file_path}\n")

def hash_filenames_to_index(root_dir, index_dir='index', key_size=2):
    os.makedirs(index_dir, exist_ok=True)
    total_file_count = sum(len(filenames) for _, _, filenames in os.walk(root_dir))
    for dirpath, _, filenames in tqdm.tqdm(os.walk(root_dir), desc="Hashing filenames", total=total_file_count):
        for filename in filenames:
            file_path = os.path.join(dirpath, filename).replace("\\", "/")
            file_path_hash = hashlib.md5(file_path.encode('utf-8')).hexdigest()
            if not file_path_hash:
                continue  # Skip files that couldn't be hashed
            key = file_path_hash[:key_size]  # Use the first N characters of the hash as a key
            index_file_path = os.path.join(index_dir, f"{key}.txt")
            with open(index_file_path, 'a', encoding='utf-8') as f:
                f.write(f"{file_path_hash} - {file_path}\n")

def create_file_list(root_dir, index_dir='index', filename='files.txt', min_file_size_mb=1, max_file_size_mb=55):
    os.makedirs(index_dir, exist_ok=True)
    index_file_path = os.path.join(index_dir, filename)
    for dirpath, _, filenames in os.walk(root_dir):
        if "$Recycle.Bin" in dirpath or "verbyNicks" in dirpath:
            continue
        for filename in filenames:
            file_path = os.path.join(dirpath, filename).replace("\\", "/")
            file_size_mb = round(os.stat(file_path).st_size/1024**2, 2)
            if file_size_mb > min_file_size_mb and file_size_mb < max_file_size_mb:
                with open(index_file_path, 'a', encoding='utf-8') as f:
                    f.write(f"{file_path}\n")

def sort_index_file(index_file_path):
    try:
        with open(index_file_path, 'r', encoding='utf-8') as f:
            lines = f.readlines()
        lines.sort()  # Sort lines alphabetically
        with open(index_file_path, 'w', encoding='utf-8') as f:
            f.writelines(lines)
    except Exception as e:
        print(f"Error occurred while sorting index file '{index_file_path}': {e}")

def sort_index_files_in_directory(index_dir):
    for index_file in os.listdir(index_dir):
        index_file_path = os.path.join(index_dir, index_file)
        sort_index_file(index_file_path)

if __name__ == "__main__":
    directory_to_hash = "C:/"
    index_dir = os.path.join('index', 'filenames_by_hash')
    #hash_filenames_to_index(directory_to_hash, index_dir, key_size=1)
    # Sort index files after writing
    #sort_index_files_in_directory(index_dir)
    # Make a list o all the files
    create_file_list(directory_to_hash, filename='files2.txt', min_file_size_mb=3.5, max_file_size_mb=129)