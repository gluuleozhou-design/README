/* Minimal win32 machine-dependent JNI definitions, for cross-compiling the Wraith native
 * attach library with mingw-w64 (no Windows JDK required). Mirrors the JDK's own win32 jni_md.h. */
#ifndef _JAVASOFT_JNI_MD_H_
#define _JAVASOFT_JNI_MD_H_

#define JNIEXPORT __declspec(dllexport)
#define JNIIMPORT __declspec(dllimport)
#define JNICALL __stdcall

typedef long jint;
typedef __int64 jlong;
typedef signed char jbyte;

#endif /* !_JAVASOFT_JNI_MD_H_ */
