# V-06 PDF 변환 및 DLP 실현 가능성

검증일은 2026-11-19입니다. 이 표의 항목 번호와 목표는 첨부 요청의 동일 번호를 따릅니다.

**공통 실행 환경** Windows 11 Home 25H2 26200.9974, Node.js 22.14.0, Windows.Data.Pdf, Windows.Media.Ocr 언어 ko.

**검증 방법** 제한된 합성 PDF를 새로 생성하고 텍스트·ASCIIHex 이미지 바이트 및 /Info 여부를 검사했습니다. OS PDF 렌더러로 양쪽을 렌더링하고 OCR 및 공개 영역 픽셀 비교를 실행했습니다.

**실행 명령 및 코드** [probe.mjs](probe.mjs), [RenderProbe.ps1](RenderProbe.ps1), [재현 명령](REPRODUCE.md).

| 검증 ID | 대상과 목적 | 기대 결과 | 실제 결과 | 판정 | 증거 | 잔여 위험 및 후속 확인 |
|---|---|---|---|---|---|---|
| V-06.01 | PDF·JPG/PNG·TXT·DOCX/XLSX/PPTX 입력 | 열거된 모든 입력이 승인 변환기에서 처리됨. | PDF 입력 두 건을 렌더링. TXT는 해시 시험만 수행하고 PNG는 출력으로 생성. | **PARTIAL** | [node.log](evidence/node.log), [render.log](evidence/render.log) | JPG/PNG·TXT·OOXML 변환과 복합 문서 미실행. |
| V-06.02 | HWPX 후속 지원으로 분리 | 현재 지원 목록 및 처리 흐름에서 HWPX 분리. | 첨부 요구사항에서 HWPX를 후속으로 지정. 샘플이나 제품 입력 처리기 없음. | **NOT TESTED** | 실행 로그 없음 | 기준서 및 처리 경로 확보 시 명시적 미지원 응답 확인. |
| V-06.03 | 원본 형식과 내용 보존 | 입력 변환·DLP 후 원본 저장 형식과 바이트가 동일. | 합성 original.txt 처리 전후 SHA-256 동일. 이 파일은 변환기에 전달하지 않았음. | **PARTIAL** | [node.log](evidence/node.log) | 실제 입력과 변환 경로, 형식별 해시 검증. |
| V-06.04 | 동일 시점 문서 외관 재현 | 지원 입력의 해당 시점 문서 외관과 비민감 영역 보존. | 합성 PDF 한 페이지의 크기와 공개 영역 렌더링 픽셀 모두 동일. | **PARTIAL** | [render.log](evidence/render.log) | 레이아웃 비교는 단순 합성 PDF 상단 36%만 해당. 폰트·페이지·도형·수식 미검증. |
| V-06.05 | 정보 영역 실제 제거·대체 | 선택 정보가 PDF 구조에서 제거되고 지정값으로 대체됨. | 새 PDF의 텍스트, 해당 RGB 값 및 메타데이터가 변경됨. 대체 텍스트 OCR 성공. | **PARTIAL** | [node.log](evidence/node.log), [render.log](evidence/render.log) | 범용 PDF 편집기가 아니라 통제된 객체 집합 재생성. 실제 문서 검증 필요. |
| V-06.06 | 제거 텍스트의 PDF 내부 잔존 | 텍스트 스트림·인코딩·주석·태그·개정 이력 등 모든 경로에서 제거. | 원본 양성 대조에서 표식 확인. 새 PDF에서 원시 표식과 해당 OCR 텍스트 부재. | **PARTIAL** | [node.log](evidence/node.log), [render.log](evidence/render.log) | 시험은 평문 연산자 및 OCR 검사. 압축·인코딩·별도 객체 미지원. |
| V-06.07 | 제거 이미지 픽셀 복구 가능성 | 민감 픽셀이 삭제되며 참조 없는 이미지와 개정 이력으로도 복구 불가. | 원본 이미지 스트림의 FA15CE가 새 PDF 스트림에서 000000으로 대체되고 옛 값 부재. | **PARTIAL** | [node.log](evidence/node.log) | 두 픽셀 ASCIIHex 입력에 한정. 마스크·썸네일·압축 파일 추가 시험. |
| V-06.08 | 메타데이터·숨겨진 객체 잔존 | 메타데이터와 민감 첨부, 주석·레이어 및 숨겨진 객체 부재. | 합성 /Info와 Subject 양성 대조 후 출력에서 해당 표식 부재. | **PARTIAL** | [node.log](evidence/node.log) | XMP·첨부·숨김 레이어·증분 업데이트는 미시험. |
| V-06.09 | 이미지 및 스캔 OCR | 래스터 이미지의 합성 표식을 OCR로 검색 가능. | 렌더링한 비트맵에서 공개 텍스트 및 제거 전 민감 텍스트 인식. | **PASS** | [render.log](evidence/render.log) | 이 시험은 실제 스캐너 입력·저해상도·한글 표식의 인식률을 평가하지 않음. |
| V-06.10 | 최종 PDF DLP 재검사 | 출력의 텍스트·이미지·메타데이터 전체를 재검사해 승인. | 새 PDF에서 REDACTED 인식, 민감 표식은 원시 데이터와 OCR에서 부재. | **PARTIAL** | [node.log](evidence/node.log), [render.log](evidence/render.log) | 표식 하나에 대한 시험. 정책, 압축 객체 및 OCR 누락 대응 미검증. |

**기술 근거** [Windows PDF API](https://learn.microsoft.com/en-us/uwp/api/windows.data.pdf), [Windows OCR API](https://learn.microsoft.com/en-us/uwp/api/windows.media.ocr.ocrengine).

## 2차 검증 — 최종 PDF 승인 게이트

2026-11-20. 합성 PDF 원시 바이트에서 표식 잔존을 확인한 사례는 승인 거부, SHA-256/HMAC 불일치는 재검사, 불확실·미완료는 검토, 사용자 승인 누락은 불허로 판정했습니다. 낮은 위험 경고·높은 위험 차단은 모의 판정 값으로 검증했습니다. 실제 DLP 기본 범주와 사용자 조정, 최종 승인과 저장 사이 동시 변경, 읽기 전용 저장소는 미검증입니다. 원본 형식 전체의 내부 뷰어는 PDF 변환 경로와 별도로 검증해야 합니다. [시험 코드](phase2.mjs) · [2차 로그](evidence/phase2.log) · [1차 OCR](evidence/render.log)

[v0.5 요구사항 매트릭스](REQUIREMENTS_VALIDATION_MATRIX.md)
