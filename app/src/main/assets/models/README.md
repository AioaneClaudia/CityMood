# mini_xception_fer2013.tflite

Model de recunoaștere a expresiilor faciale folosit de CityMood.

- Arhitectură: mini-Xception (Arriaga, Valdenegro-Toro, Plöger, 2017,
  „Real-time Convolutional Neural Networks for Emotion and Gender Classification”)
- Ponderi: `fer2013_mini_XCEPTION.102-0.66.hdf5` din https://github.com/oarriaga/face_classification
  (licență MIT, Copyright (c) 2017 Octavio Arriaga), antrenat pe FER-2013, ~66% acuratețe pe test
- Convertit din Keras în TFLite / LiteRT, fără cuantizare (float32). Diferența maximă
  între ieșirile Keras și TFLite pe 20 de intrări aleatoare: 7.2e-7.
- Intrare: [1, 64, 64, 1] float32, imagine în tonuri de gri normalizată la [-1, 1]
  ((pixel / 255 - 0.5) * 2)
- Ieșire: [1, 7] softmax, în ordinea: angry, disgust, fear, happy, sad, surprise, neutral
- Parametri: 58,423 · dimensiune: ~240 KB
