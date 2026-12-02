package com.expressive.files.shizuku;

interface IShizukuFileService {
    void destroy();
    String listDirectoryJson(String dirPath);
    boolean copyFile(String srcPath, String destPath);
    boolean deletePath(String targetPath);
}
